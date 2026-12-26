# Freedom Store

**Pacote:** `com.arend.freedom.updater` · **Categoria:** Sistema

A loja de apps do Freedom: instala, atualiza e desinstala, com apps oficiais e da comunidade separados
por categoria.

<figure markdown>
  ![Freedom Store](../assets/loja.png){ width="300" }
</figure>

## Instalar e atualizar

- **Catálogo:** apps por categoria, com busca que ignora acentos e uma página por app (descrição,
  versão, tamanho e origem).
- **Fila:** toque em vários apps e eles baixam em sequência, com progresso.
- **Segurança:** antes de instalar, a loja confere se o APK baixado é mesmo do pacote anunciado no
  catálogo.
- **Meus apps:** atualizar (um ou todos), abrir e desinstalar. Launcher, Settings e a própria loja são
  do sistema e não têm o botão de desinstalar.
- **Verificar atualizações** (nas [Configurações](settings.md)) abre a loja direto em **Meus apps**.

## Catálogos da comunidade

Qualquer pessoa pode publicar apps para o Freedom. Em **[Instalador](installer.md) → Catálogos da
comunidade…**, cola-se o link de um catálogo (um JSON por HTTPS). Os apps aparecem sob **Community
apps**, com um aviso de que o Freedom não os revisa; nunca são obrigatórios nem pré-selecionados.

O formato do catálogo está em [Criar um app Freedom](../criar-app.md#publicar-seu-proprio-catalogo).

## Versões

O `versionCode` de cada app é o **número de commits** que tocaram aquele app (ou o `core` e os arquivos
de build compartilhados), calculado pelo CI. Quando ele sobe, a loja oferece a atualização.
