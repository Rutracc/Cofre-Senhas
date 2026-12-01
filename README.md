# Cofre de Senhas

Gerenciador de senhas no mesmo molde do **Minhas Contas**: uma página única (`index.html`) que funciona
como site/app no iPhone e dentro do **APK** do Android, com sincronização pelo Firebase.

- Login por **e-mail e senha** ou **Google** (a mesma conta abre o cofre em qualquer celular).
- Os dados são **criptografados no celular** (AES-256-GCM, chave derivada da **senha mestra** com PBKDF2-SHA256, 600 mil iterações) antes de ir para a nuvem. O Firebase/Google só guarda texto cifrado.
- Entrar na conta traz o cofre cifrado; a **senha mestra** abre. **Se a senha mestra for esquecida, não há recuperação.**
- Trava por digital (APK), bloqueio automático (1 min fora do app ou 3 min parado), área de transferência limpa em 30 s, sem print de tela no APK.
- Importa a tabela do Word/Excel e backups `.cofre` do programa de Windows (formato igual).

## Colocar no ar (uma vez só)

### 1. Firebase (projeto `minhas-contas-163dd`, o mesmo do Minhas Contas)
1. **Authentication → Método de login**: confirme **E-mail/senha** ativado e **ative o Google**.
2. **Authentication → Configurações → Domínios autorizados** → adicione `rutracc.github.io`.
3. **Firestore Database → Regras**: **não apague** as regras que já existem. Copie só o bloco
   `match /cofres/{uid} { ... }` do arquivo `firestore.rules` e cole **dentro** de
   `match /databases/{database}/documents { ... }`. Toque em **Publicar**.

### 2. GitHub
1. Repositório **Cofre-Senhas** (público) com estes arquivos.
2. **Settings → Pages → Branch: main / (root) → Save**. O site fica em `https://rutracc.github.io/Cofre-Senhas/`.
3. O GitHub Actions gera o APK a cada alteração. Baixe em **Releases → CofreSenhas.apk**.

### 3. Instalar
- **Android:** baixe o `CofreSenhas.apk` em Releases e instale.
- **iPhone:** abra o site no Safari → Compartilhar → **Adicionar à Tela de Início**.

## Como usar
1. Entre com e-mail e senha da conta (ou Google).
2. Na primeira vez, crie a **senha mestra** (mín. 10 caracteres).
3. Menu ⋮ → **Importar tabela** e cole a tabela do Word (colunas: Aplicativo, Login, Senha).
4. Trocou de celular? Instale o app, entre na mesma conta e digite a senha mestra.

## Observações técnicas
- Cofre na nuvem: `cofres/{uid}` com `v, iter, salt, nonce, ct, rev, updatedAt` (tudo cifrado ou metadado).
- Edições simultâneas em dois celulares são mescladas por registro (vence o mais recente; exclusões propagam).
- Login com Google no APK: abre o navegador na página `entrar.html` e volta ao app pelo link `br.rutracc.cofresenhas://login`.
- Se o nome do repositório for diferente, troque o endereço `SITE` no começo do script de `index.html`.
