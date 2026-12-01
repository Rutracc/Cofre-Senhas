// Cofre de Senhas para Windows: abre o MESMO app do celular (mesma tela, mesma conta, mesma nuvem)
// numa janela própria. As telas ficam dentro deste .exe e rodam só neste computador (localhost).
package main

import (
	"embed"
	"fmt"
	"io"
	"io/fs"
	"net"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"sync/atomic"
	"time"
)

//go:embed web
var web embed.FS

const porta = "47831"

// "localhost" é um endereço já autorizado pelo Firebase para o login com Google.
var endereco = "http://localhost:" + porta + "/index.html"

func main() {
	sub, _ := fs.Sub(web, "web")
	var ultimo atomic.Int64
	ultimo.Store(time.Now().Unix())

	mux := http.NewServeMux()
	mux.HandleFunc("/__cofre", func(w http.ResponseWriter, r *http.Request) { io.WriteString(w, "cofre-ok") })
	files := http.FileServer(http.FS(sub))
	mux.Handle("/", files)
	h := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		// bloqueia "DNS rebinding": só atende pelo nome local
		host := strings.ToLower(r.Host)
		if host != "localhost:"+porta && host != "127.0.0.1:"+porta {
			http.Error(w, "negado", http.StatusForbidden)
			return
		}
		ultimo.Store(time.Now().Unix())
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Referrer-Policy", "no-referrer")
		if r.URL.Path == "/" || r.URL.Path == "/index.html" {
			b, _ := fs.ReadFile(sub, "index.html")
			w.Header().Set("Content-Type", "text/html; charset=utf-8")
			w.Write(b)
			return
		}
		mux.ServeHTTP(w, r)
	})

	ln, err := net.Listen("tcp", "127.0.0.1:"+porta)
	if err != nil {
		// já existe uma janela do Cofre aberta: só traz outra janela para ela
		if c, e := http.Get("http://127.0.0.1:" + porta + "/__cofre"); e == nil {
			c.Body.Close()
			abrir()
			return
		}
		fmt.Fprintln(os.Stderr, "A porta "+porta+" está ocupada por outro programa.")
		os.Exit(1)
	}
	srv := &http.Server{Handler: h, ReadHeaderTimeout: 10 * time.Second}
	go srv.Serve(ln)

	if os.Getenv("COFRE_SEM_JANELA") == "1" { // modo de teste
		select {}
	}
	t0 := time.Now()
	if p := abrir(); p != nil {
		p.Wait() // fecha o servidor quando a janela for fechada
		if time.Since(t0) > 10*time.Second {
			return
		}
		// o navegador passou o comando para outra instância e saiu logo: segue no modo por inatividade
	}
	// navegador padrão (não dá para saber quando fecha): encerra depois de 30 min sem uso
	for {
		time.Sleep(time.Minute)
		if time.Now().Unix()-ultimo.Load() > 1800 {
			return
		}
	}
}

func perfil() string {
	base := os.Getenv("LOCALAPPDATA")
	if base == "" {
		d, _ := os.UserConfigDir()
		base = d
	}
	return filepath.Join(base, "CofreSenhas", "perfil")
}

// Abre uma janela de aplicativo (Edge ou Chrome) com um perfil só do Cofre, para os dados e o login ficarem guardados.
func abrir() *os.Process {
	var candidatos []string
	if runtime.GOOS == "windows" {
		for _, v := range []string{"ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA"} {
			b := os.Getenv(v)
			if b == "" {
				continue
			}
			candidatos = append(candidatos,
				filepath.Join(b, "Microsoft", "Edge", "Application", "msedge.exe"),
				filepath.Join(b, "Google", "Chrome", "Application", "chrome.exe"))
		}
	} else {
		candidatos = []string{"/usr/bin/google-chrome", "/usr/bin/chromium", "/usr/bin/microsoft-edge"}
	}
	for _, exe := range candidatos {
		if _, err := os.Stat(exe); err != nil {
			continue
		}
		os.MkdirAll(perfil(), 0o700)
		cmd := exec.Command(exe, "--app="+endereco, "--user-data-dir="+perfil(), "--window-size=1200,820",
			"--no-first-run", "--no-default-browser-check")
		if err := cmd.Start(); err == nil {
			return cmd.Process
		}
	}
	if runtime.GOOS == "windows" {
		exec.Command("rundll32", "url.dll,FileProtocolHandler", endereco).Start()
	}
	return nil
}
