# Temas e personalização

O visual do Freedom é controlado por **temas**. Trocar de tema muda as cores de todos os apps que usam
o `core` do projeto, de uma vez.

## Temas embutidos

São 8:

| Tema | Clima |
|---|---|
| `eagle` | o padrão, ciano sobre azul-escuro (a águia) |
| `ember` | brasa, tons quentes |
| `matrix` | verde sobre preto |
| `crimson` | vermelho |
| `violet` | violeta |
| `ocean` | azul |
| `amber` | âmbar |
| `mono` | monocromático |

## Como trocar

- No **launcher**: menu → **Theme**.
- Nas **Configurações**.
- No **terminal**: `theme <nome>` (ex.: `theme matrix`).

O tema ativo fica salvo em `Freedom/config/theme`.

## Criar um tema próprio

Crie uma pasta em `Freedom/themes/<nome>/` com um arquivo `theme.json`:

```json
{
  "background": "#0B0F14",
  "surface": "#131A22",
  "panel": "#E6101820",
  "accent": "#2F9BFF",
  "text": "#E6EDF3",
  "textDim": "#8B98A5",
  "promptUser": "#2F9BFF",
  "promptPath": "#E6EDF3"
}
```

- As chaves que faltarem usam o tema padrão **eagle** como base, então dá para mudar só uma ou duas cores.
- Depois de criar, `theme <nome>` no terminal ou **Theme** no launcher já reconhece a pasta.

## Papéis de parede

O Freedom vem com vários papéis de parede próprios. Para usar os seus, coloque as imagens em
`Freedom/wallpapers/` — elas aparecem na lista das Configurações. Veja [A pasta Freedom](pasta-freedom.md#papeis-de-parede).

## Modo leve

Nas Configurações, o **Modo leve** desliga animações para o sistema ficar mais fluido em aparelhos
fracos. Ele liga sozinho em aparelhos com menos de **3 GB de RAM**.
