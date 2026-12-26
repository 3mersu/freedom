# Compilar e contribuir

O Freedom é todo código aberto (**GPL-3.0**) e mora num repositório só:
[github.com/3mersu/freedom](https://github.com/3mersu/freedom).

## Compilar

**Não precisa de PC:** cada push na branch `main` compila tudo no **GitHub Actions** e atualiza a
release [Nightly](https://github.com/3mersu/freedom/releases/tag/nightly) com os APKs, o catálogo e os
bundles do sistema de arquivos.

Para compilar localmente, você precisa de **JDK 21 + Android SDK**:

```sh
./gradlew assembleDebug      # APKs de debug
./gradlew testDebugUnitTest  # os testes unitários
```

## Estrutura do repositório

```
core/        tema, contrato de apps, pasta Freedom compartilhada
launcher/    tela inicial
terminal/    terminal
settings/    configurações
installer/   instalador
updater/     Freedom Store
tools/<app>/ cada ferramenta
repo/        index.json: catálogo de apps oficiais
filesystem/  sistema de arquivos padrão (web apps + wallpapers)
docs/        como criar um app compatível
wiki/        esta wiki (site do GitHub Pages)
keystore/    chave de desenvolvimento (pública de propósito)
```

## Versões

O `versionCode` de cada app é o **número de commits** que tocaram aquele app (ou o `core` e os arquivos
de build compartilhados). O script `.github/scripts/versions.sh` calcula isso no CI e gera o catálogo
com as versões. Quando o número sobe, a [Freedom Store](apps/updater.md) oferece a atualização.

## A release Nightly

Todo push na `main` atualiza a pré-release **Nightly**, para os APKs mais novos poderem ser baixados
direto do celular. Tags `v*` criam releases numeradas.

## Editar a wiki

Esta wiki é um site **[MkDocs Material](https://squidfunk.github.io/mkdocs-material/)** publicado no
GitHub Pages a partir da pasta `wiki/`.

```sh
cd wiki
pip install mkdocs-material
mkdocs serve   # prévia em http://127.0.0.1:8000
```

- As páginas são Markdown em `wiki/docs/`.
- A estrutura do menu fica em `wiki/mkdocs.yml`, na seção `nav`.
- Cada app tem a sua página em `wiki/docs/apps/<id>.md` (veja
  [Criar um app Freedom](criar-app.md#pagina-de-ajuda-na-wiki)).
- Ao abrir um PR que adiciona uma ferramenta, adicione também a página dela aqui — o CI publica o site
  no mesmo passo.

## Contribuir

Abra uma issue ou um PR no [repositório](https://github.com/3mersu/freedom). Os APKs de cada PR são
compilados pelo CI, então dá para testar antes de aprovar.
