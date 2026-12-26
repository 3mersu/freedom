# Freedom

<a href="https://github.com/3mersu/freedom/releases/download/nightly/freedom-installer.apk"><img src="docs/download-installer.svg" alt="Baixar o Instalador do Freedom" width="440"></a>

**Baixe só o Instalador.** Ele baixa e instala o Launcher, o Terminal e os outros apps pra você.
*Only download the installer: it gets the launcher and all the other apps for you.*

**Freedom** transforma o Android num sistema próprio, inspirado nas distros Linux de pentest, **sem root**.
Ele é dividido em apps separados que se encaixam: launcher, terminal, instalador, temas e ferramentas.

*Freedom turns Android into its own pentest-distro-inspired system, **no root needed**, built from separate apps that fit together.*

> O símbolo do Freedom é uma águia: liberdade.

## Apps

| App | Pacote | Estado |
|---|---|---|
| Launcher | `com.arend.freedom.launcher` | MVP: tela inicial, painel superior, menu por categorias, temas, modo imersivo, "Sair do Freedom" |
| Terminal | `com.arend.freedom.terminal` | MVP: `cd ls l la ll pwd mkdir rm rmdir touch cat echo cp mv clear history whoami uname date exit apps open theme edit nano sh` |
| Hash | `com.arend.freedom.tools.hash` | MD5/SHA-1/SHA-256/SHA-512 de texto e arquivos |
| Encoder/Decoder | `com.arend.freedom.tools.encoder` | Codifica e decodifica Base64, Hex, URL e ROT13 e lê tokens JWT (sem verificar a assinatura); offline |
| Editor | `com.arend.freedom.tools.editor` | Editor de textos (abrir, salvar, salvar como, buscar); `edit arquivo` ou `nano arquivo` no Terminal |
| Arquivos | `com.arend.freedom.tools.files` | Gerenciador de arquivos: atalhos, nova pasta/arquivo, renomear, copiar, recortar, colar, apagar, compartilhar; textos abrem no Editor |
| WebApp | `com.arend.freedom.tools.webapp` | Sites salvos (em `Freedom/config/webapps.json`) que abrem num navegador interno |
| Gravador USB | `com.arend.freedom.tools.usbwriter` | Pendrive bootável a partir de ISO Linux via OTG, sem root |
| Antivírus | `com.arend.freedom.tools.scanner` | Examina armazenamento interno e pendrives: malware conhecido (SHA-256, MalwareBazaar) e arquivos suspeitos; quarentena e relatório |
| Cofre | `com.arend.freedom.tools.vault` | Cofre de senhas offline (AES-256-GCM + senha mestra), gerador de senhas, backup criptografado |
| Auditor web | `com.arend.freedom.tools.webaudit` | Verificação passiva de segurança de sites: HTTPS, certificado, cabeçalhos, cookies; nota e correções |
| Port Scanner | `com.arend.freedom.tools.portscanner` | Portas TCP e UDP abertas em um host, com o serviço comum de cada uma e progresso em tempo real |
| Network Info | `com.arend.freedom.tools.netinfo` | IP local e público, gateway, DNS e descoberta dos aparelhos na rede local |
| Esteganografia | `com.arend.freedom.tools.stego` | Esconde arquivos e mensagens em imagens (salvas em PNG) e áudios WAV, com senha (AES-256-GCM), e extrai; offline. Formato próprio, não compatível com o steghide |
| Metadata Viewer | `com.arend.freedom.tools.exif` | Metadados de qualquer arquivo, offline: tipo real, datas, MD5/SHA-1/SHA-256; GPS e câmera de fotos e vídeos; autor, programa e datas de PDF, Office, LibreOffice e EPUB; tags de áudio; conteúdo de ZIP |
| Wordlist Generator | `com.arend.freedom.tools.wordlist` | Gera listas de senhas (charset combinatório, mangling de palavras-alvo estilo CUPP/John e transformação de wordlist) e salva em `Freedom/wordlists/` para o Bruteforce |
| Instalador | `com.arend.freedom.installer` | Assistente: idioma, licença, permissões, escolha dos apps do `repo/index.json` com espaço necessário x livre, tema, download e instalação, tela inicial |
| Freedom Store | `com.arend.freedom.updater` | Loja de apps: catálogo oficial e da comunidade por categoria, com busca; aba "Meus apps" para atualizar e desinstalar |
| Settings | `com.arend.freedom.settings` | Temas, papéis de parede (importar imagem), idioma EN/PT para todos os apps, apps do menu, informações do sistema, sair do Freedom |

## Instalar

1. No celular, baixe o **[Instalador](https://github.com/3mersu/freedom/releases/download/nightly/freedom-installer.apk)**. É o único arquivo que você precisa baixar.
2. Abra o arquivo baixado. Se o Android avisar, permita instalar apps dessa fonte.
3. Siga o Instalador: ele baixa e instala o Launcher e os apps que você escolher.
4. No fim, escolha **Freedom** como tela inicial.

Pra voltar ao Android, abra o menu (águia no canto) > **Sair do Freedom**.

Os APKs separados de cada app ficam na release [Nightly](https://github.com/3mersu/freedom/releases/tag/nightly), pra quem quiser um app específico.

## Compilar

Não precisa de PC: cada push na `main` compila tudo no GitHub Actions e atualiza a release Nightly.

Localmente: JDK 21 + Android SDK, depois `./gradlew assembleDebug`.

## Estrutura

```
core/       tema, contrato de apps, pasta Freedom compartilhada
launcher/   tela inicial
terminal/   terminal
repo/       index.json: catálogo de apps oficiais (usado pelo instalador)
docs/       como criar um app compatível com o Freedom
keystore/   chave de desenvolvimento (pública de propósito; releases oficiais usarão outra)
```

## Área de trabalho

- Segure e arraste um ícone pra mudar de lugar. Solte um app sobre outro pra criar uma pasta, ou sobre uma pasta pra colocar dentro.
- Segure sem arrastar: adicionar à barra de tarefas, tirar da área de trabalho, renomear ou remover pasta.
- No menu de apps, segure um app pra adicionar à área de trabalho ou à barra de tarefas.
- A barra de tarefas mostra só os favoritos; segure um deles pra remover. Pra ver também os apps abertos,
  ligue em Configurações > **Apps abertos na barra de tarefas**.
- Os arquivos e pastas de `Freedom/Desktop` aparecem na área de trabalho (até 120 itens; o resto fica só na pasta).
  Segure um espaço vazio pra criar pasta ou arquivo, e solte um arquivo sobre uma pasta pra movê-lo pra dentro.
- Widgets (menu > Widgets…): relógio, calendário, clima (Open-Meteo, por localização aproximada), monitor do sistema e nota.
- O layout fica em `Freedom/config/desktop.json`.

## Menu de aplicativos

O menu mostra automaticamente:
1. apps que seguem o contrato Freedom (veja abaixo);
2. qualquer app instalado com pacote `com.arend.*`;
3. apps Android que o usuário adicionar em **menu > Adicionar apps…** (ex.: Termux, navegador), pra usar sem sair do Freedom.

A lista de apps adicionados fica em `Freedom/config/extra_apps`.

A busca no topo do menu é universal: além dos apps, encontra configurações, arquivos (pasta Freedom e
Downloads) e roda o texto digitado como comando no terminal.

## Terminal + Termux

O terminal do Freedom tem comandos próprios (`help` lista todos) e pode mandar comandos para o
[Termux](https://github.com/termux/termux-app), que traz pacotes Linux de verdade sem root:

- `tx <comando>` roda no Termux em segundo plano e mostra a saída no Freedom (ex.: `tx pkg install python`);
- `tx -t <comando>` abre numa sessão do Termux, para programas interativos (nano, htop);
- `termux` abre o Termux; `termux setup` mostra como conectar (uma vez só):

```sh
mkdir -p ~/.termux
echo allow-external-apps=true >> ~/.termux/termux.properties
termux-reload-settings
```

## Criar um app Freedom

Qualquer app pode aparecer no menu do Freedom. Veja [docs/CREATING_APPS.md](docs/CREATING_APPS.md).

## Celulares mais antigos

O Freedom foi pensado pra rodar bem num celular secundário:
- funciona a partir do **Android 7.0** (o mínimo das bibliotecas de interface usadas);
- APKs de ~1 MB cada (R8 ativado);
- papéis de parede carregados no tamanho da tela, com metade da memória;
- **Modo leve** (Configurações): desliga animações. Liga sozinho em aparelhos com menos de 3 GB de RAM.

## Limites do Android sem root

- As barras do sistema ficam escondidas, mas voltam por um instante se o usuário deslizar da borda.
- A tela de bloqueio e as Configurações do Android não podem ser substituídas.
- O Android pede confirmação pra instalar cada app.
- Pentest sem root: scan TCP, DNS, HTTP, wordlists e hashes, sim. Modo monitor de Wi-Fi e pacotes raw, não.

## Autor

Feito por **[@elliot.alderson.404](https://instagram.com/elliot.alderson.404)** no Instagram.

## Licença

[GPL-3.0](LICENSE). O visual é inspirado em distros de pentest, mas toda a arte é própria.
