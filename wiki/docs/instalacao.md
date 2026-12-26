# Instalação

O Freedom é um conjunto de apps separados. Você pode instalar tudo de uma vez pelo **Instalador** ou
baixar os APKs à mão. Nenhum deles precisa de root.

## Antes de começar

- Android **7.0** ou superior.
- Permitir **instalação de apps de fontes desconhecidas** (o Android pede isso na primeira instalação).
- Cerca de **20–40 MB** livres para o sistema básico; mais, conforme as ferramentas escolhidas.

## Opção 1 — Pelo Instalador (recomendado)

O **Instalador Freedom** funciona como um instalador de Linux: você escolhe o que vem junto.

1. Baixe e instale **`freedom-installer.apk`** da release
   [Nightly](https://github.com/3mersu/freedom/releases/tag/nightly).
2. Abra o Instalador e siga o assistente:
   - **Idioma** (inglês ou português);
   - **Licença** (GPL-3.0);
   - **Permissões** (acesso a todos os arquivos, usado pelo launcher para guardar as configurações);
   - **Escolha dos apps**, com o **espaço necessário x o espaço livre** do aparelho;
   - **Tema** e **papel de parede**;
   - **Download e instalação** (o Android pede confirmação para cada APK);
   - Ao final, ele baixa o **sistema de arquivos padrão** (web apps e wallpapers do idioma escolhido) e
     oferece definir o **Freedom como tela inicial**.

!!! note "Por que o Android confirma cada app?"
    Sem root, o sistema sempre pede a sua confirmação para instalar um APK. É uma proteção do Android, não um erro.

## Opção 2 — APKs à mão

Baixe da release [Nightly](https://github.com/3mersu/freedom/releases/tag/nightly) e instale pelo menos:

- `freedom-launcher.apk` — a tela inicial (**obrigatório**);
- `freedom-settings.apk` — temas, idioma, informações do sistema (**obrigatório**);
- `freedom-terminal.apk` — o terminal;
- `freedom-updater.apk` — a **Freedom Store**, para instalar e atualizar o resto.

Depois, use a Freedom Store para instalar as ferramentas que quiser.

## Definir o Freedom como tela inicial

1. Toque no botão **início** do aparelho (ou abra Configurações do Android → **Apps padrão → App de início**).
2. Escolha **Freedom**.
3. Marque como padrão, se o Android perguntar.

## Voltar ao Android

Abra o menu de apps (toque na **águia** no canto) → **Sair do Freedom**. Isso devolve a tela inicial
padrão do aparelho. O Freedom continua instalado e é só escolhê-lo de novo como tela inicial para voltar.

## Atualizar

Depois de instalado uma vez, o Freedom se atualiza sozinho:

- **Configurações → Verificar atualizações** abre a Freedom Store direto na aba **Meus apps**;
- lá você atualiza um app ou todos de uma vez.

Mais detalhes em [Instalador](apps/installer.md) e [Freedom Store](apps/updater.md).

!!! warning "Precisa do repositório público"
    O instalador e a loja baixam o catálogo e os APKs direto do GitHub. Isso só funciona com o
    repositório **público** (o que já é o caso do `3mersu/freedom`).
