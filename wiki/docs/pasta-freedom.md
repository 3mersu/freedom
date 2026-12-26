# A pasta Freedom

Tudo que o sistema guarda fica em uma pasta visível e editável no armazenamento interno:

```
/storage/emulated/0/Freedom/
```

Como ela é aberta, você pode fazer backup, editar à mão ou levar para outro aparelho.

## Estrutura

| Pasta | Conteúdo |
|---|---|
| `home/` | a pasta inicial (`~`) do terminal |
| `home/Desktop/` | os arquivos e pastas que aparecem na área de trabalho |
| `wallpapers/` | os papéis de parede (carregados direto da pasta) |
| `themes/<nome>/theme.json` | temas personalizados |
| `config/` | pequenas configurações em texto (`theme`, `wallpaper`…) |
| `config/desktop.json` | o layout da área de trabalho |
| `config/webapps.json` | os web apps salvos |
| `config/extra_apps` | apps do Android adicionados ao menu |
| `wordlists/` | listas geradas pelo Wordlist Generator |

## Arquivos de configuração

Os arquivos em `config/` são de texto simples. Por exemplo, para fixar um tema sem abrir o app, basta
escrever o nome do tema em `config/theme`, ou o nome de um arquivo em `config/wallpaper` para escolher
o papel de parede.

## Papéis de parede

Qualquer imagem na pasta `wallpapers/` aparece na lista das Configurações. Você pode:

- escrever o nome do arquivo em `config/wallpaper`, **ou**
- nomear uma imagem como `current.jpg`.

## Backup

Como está tudo numa pasta só, um backup do Freedom é simplesmente **copiar a pasta `Freedom/`**. Para
restaurar, copie de volta — o sistema reusa o que encontrar e nunca sobrescreve sem você pedir.

!!! tip
    O instalador extrai o sistema de arquivos padrão **sem apagar** nada que já exista. Então dá para
    reinstalar por cima sem perder seus wallpapers, temas e configurações.
