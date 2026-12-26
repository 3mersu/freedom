# Terminal

**Pacote:** `com.arend.freedom.terminal` · **Categoria:** Sistema

Um terminal com comandos próprios e uma ponte para o [Termux](#termux), que traz pacotes Linux de
verdade sem root. A pasta inicial (`~`) é `/storage/emulated/0/Freedom/home`.

## Comandos integrados

Digite `help` para listar todos. Os principais:

| Comando | O que faz |
|---|---|
| `cd`, `pwd` | navegar e mostrar a pasta atual |
| `ls`, `l`, `la`, `ll` | listar arquivos (variações de detalhe e ocultos) |
| `mkdir`, `rmdir` | criar e remover pastas |
| `touch`, `rm` | criar e apagar arquivos |
| `cat`, `echo` | ver conteúdo e imprimir texto |
| `cp`, `mv` | copiar e mover |
| `clear`, `history` | limpar a tela e ver o histórico |
| `whoami`, `uname`, `date` | informações básicas |
| `apps` | listar os apps do Freedom |
| `open <app>` | abrir um app pelo nome |
| `theme <nome>` | trocar o tema (eagle, ember, matrix, crimson, violet, ocean, amber, mono) |
| `edit <arquivo>`, `nano <arquivo>` | abrir o arquivo no [Editor](editor.md) |
| `sh` | executar comandos de shell |
| `exit` | fechar o terminal |

## Termux

O terminal conversa com o **[Termux](https://github.com/termux/termux-app)**, que instala pacotes Linux
reais (Python, nmap…) sem root:

| Comando | O que faz |
|---|---|
| `tx <comando>` | roda no Termux em segundo plano e mostra a saída no Freedom (ex.: `tx pkg install python`) |
| `tx -t <comando>` | abre numa sessão do Termux, para programas interativos (nano, htop) |
| `termux` | abre o Termux |
| `termux setup` | mostra como conectar (uma vez só) |

### Conectar o Termux (uma vez)

```sh
mkdir -p ~/.termux
echo allow-external-apps=true >> ~/.termux/termux.properties
termux-reload-settings
```

!!! tip
    Instale o Termux pela [F-Droid](https://f-droid.org/packages/com.termux/) ou pelo GitHub oficial.
    A versão da Play Store está desatualizada e pode não funcionar com `allow-external-apps`.
