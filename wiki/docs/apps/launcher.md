# Launcher

**Pacote:** `com.arend.freedom.launcher` · **Categoria:** Sistema · **Obrigatório**

O Launcher é o coração do Freedom: a tela inicial, as barras do sistema, o menu de aplicativos e a área
de trabalho.

<figure markdown>
  ![Área de trabalho com widgets e pastas](../assets/desktop.png){ width="300" }
</figure>

## As barras

- **Em cima:** a barra de status (hora, bateria, notificações do Android).
- **Embaixo:** a barra de tarefas, com o botão de **apps** (a águia) e os apps favoritados.

Por padrão, a barra mostra só os **favoritos**. Para ver também os apps abertos pelo Freedom, ligue em
**[Settings](settings.md) → Apps abertos na barra de tarefas**.

!!! note "Limite sem root"
    O Android não deixa um app comum saber quais outros estão abertos, então a barra lista só os apps
    abertos **pelo próprio Freedom**. Veja a [FAQ](../faq.md).

## Área de trabalho

São **3 páginas**, cada uma com seus ícones, pastas, arquivos e widgets. Tudo fica salvo em
`Freedom/config/desktop.json`.

- **Mudar de página:** arraste para os lados. Os pontos embaixo mostram em qual você está, e o botão
  **Início** volta para a primeira.
- **Mover:** segure e arraste um ícone. Para levar a outra página, segure o ícone na **borda da tela** até
  ela virar.
- **Criar pasta:** solte um app sobre outro, ou sobre uma pasta.
- **Menu de um ícone** (segure sem arrastar): adicionar à barra de tarefas, tirar da área de trabalho,
  renomear ou remover pasta.
- **Arquivos:** os itens em `Freedom/home/Desktop` aparecem na área de trabalho (até 120). Os novos entram na primeira
  página, ou na página em que você os criou.

## Widgets

Menu → **Widgets…**: relógio, calendário, clima (Open-Meteo, por localização aproximada), monitor do
sistema e nota rápida. A lista vale para a página que está na tela.

Segure um widget para subir, **mover para outra página** ou remover.

## Menu de aplicativos

Toque na águia. O menu mostra automaticamente:

1. apps que seguem o [contrato Freedom](../criar-app.md);
2. qualquer app com pacote `com.arend.*`;
3. apps do Android que você adicionar em **menu → Adicionar apps…** (a lista fica em
   `Freedom/config/extra_apps`).

Os apps ficam separados por categoria. A **busca** no topo é universal: encontra apps (por nome, tags e
pacote), configurações, arquivos (pasta Freedom e Downloads) e roda o texto como comando no terminal.

## Modo imersivo e tela de bloqueio

- **Modo imersivo:** esconde as barras do sistema; elas voltam por um instante ao deslizar da borda.
- **Tela de bloqueio opcional:** uma tela própria do Freedom, que não substitui a do Android.

## Temas e papéis de parede

Troque pelo menu (**Theme**) ou pelas [Configurações](settings.md). Veja
[Temas e personalização](../temas.md).
