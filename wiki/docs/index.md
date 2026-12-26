# Freedom

**Freedom** transforma o Android num sistema próprio, inspirado nas distros Linux de pentest, **sem root**.
Ele é dividido em apps separados que se encaixam: launcher, terminal, instalador, temas e um conjunto de ferramentas.

> O símbolo do Freedom é uma águia: liberdade.

<figure markdown>
  ![Área de trabalho do Freedom com widgets e pastas](assets/desktop.png){ width="320" }
  <figcaption>Área de trabalho personalizável do launcher.</figcaption>
</figure>

## Para que serve

A ideia nasceu de querer um ambiente estilo Kali num celular comum, sem conseguir instalar um Linux de verdade
(aparelho bloqueado, sem root). Em vez disso, o Freedom monta por cima do próprio Android uma experiência própria:
tela inicial, menu de aplicativos, terminal e ferramentas de pentest e OSINT — tudo em apps de código aberto que
rodam sem permissões de superusuário.

## Destaques

- **Launcher** com tela inicial, barra de status em cima, barra de tarefas embaixo, menu por categorias,
  área de trabalho com ícones, pastas e widgets.
- **Terminal** com comandos próprios e ponte para o [Termux](apps/terminal.md#termux).
- **Mais de 20 ferramentas** de coleta de informações, senhas, rede, web, utilitários e sistema. Veja a
  página [Apps](apps/index.md).
- **Instalador** estilo Linux: escolhe idioma, apps, tema e papel de parede, e mostra o espaço necessário.
- **Freedom Store**: loja de apps oficiais e da comunidade, com atualização automática.
- **8 temas** e vários papéis de parede próprios, tudo personalizável pela pasta `Freedom/`.
- **Sem root** e **GPL-3.0**: código aberto, arte própria.

## Instalação rápida

1. Baixe os APKs na release **[Nightly](https://github.com/3mersu/freedom/releases/tag/nightly)**.
2. Instale o **Launcher**, o **Terminal** e o **Settings** (e o **Freedom Store** para atualizar o resto).
3. Toque em "início" e escolha **Freedom** como tela inicial.
4. Para voltar ao Android a qualquer momento: menu (águia no canto) → **Sair do Freedom**.

O passo a passo completo, incluindo o uso do instalador, está em **[Instalação](instalacao.md)**.

## Por onde começar

| Quero… | Página |
|---|---|
| Instalar o Freedom no meu celular | [Instalação](instalacao.md) |
| Entender a tela inicial, widgets e pastas | [Launcher](apps/launcher.md) |
| Usar o terminal e o Termux | [Terminal](apps/terminal.md) |
| Ver todos os apps e ferramentas | [Apps](apps/index.md) |
| Instalar e atualizar apps | [Freedom Store](apps/updater.md) |
| Mudar temas e papéis de parede | [Temas e personalização](temas.md) |
| Criar meu próprio app Freedom | [Criar um app Freedom](criar-app.md) |
| Compilar o projeto ou contribuir | [Compilar e contribuir](compilar.md) |
| Saber o que dá e o que não dá sem root | [Perguntas frequentes](faq.md) |

## Requisitos

- **Android 7.0** ou superior.
- Pensado para rodar bem num **celular secundário**: APKs de ~1 MB, papéis de parede carregados no
  tamanho da tela, e um **Modo leve** que desliga animações (liga sozinho em aparelhos com menos de 3 GB de RAM).

!!! info "Uso responsável"
    O Freedom reúne ferramentas de segurança para **estudo e testes nos seus próprios sistemas e redes,
    ou em alvos que você tem autorização para testar**. Use com responsabilidade e dentro da lei.
