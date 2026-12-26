# Instalador

**Pacote:** `com.arend.freedom.installer` · **Categoria:** Sistema

Instala o Freedom do jeito que você escolher, como um instalador de Linux. Ele lê o catálogo oficial de
`repo/index.json`.

<figure markdown>
  ![Tela pós-instalação do instalador](../assets/instalador-pos.png){ width="300" }
</figure>

## O assistente, passo a passo

1. **Idioma** — inglês ou português.
2. **Licença** — GPL-3.0.
3. **Permissões** — acesso a todos os arquivos (usado pelo [Launcher](launcher.md) para guardar as
   configurações).
4. **Escolha dos apps** — com o **espaço necessário x o espaço livre** do aparelho.
5. **Tema e papel de parede**.
6. **Download e instalação** — o Android confirma cada APK.
7. **Sistema de arquivos padrão** — baixa o bundle do idioma escolhido (web apps + wallpapers) e extrai
   na pasta Freedom, **sem nunca sobrescrever** o que você já tem.
8. **Tela inicial** — oferece definir o Freedom como home.

!!! warning "Precisa do repositório público"
    O instalador baixa o catálogo e os APKs direto do GitHub, o que só funciona com o repositório
    público (já é o caso do `3mersu/freedom`).

Para o passo a passo completo de instalação, veja [Instalação](../instalacao.md). Depois da primeira
vez, as atualizações passam a ser pela [Freedom Store](updater.md).
