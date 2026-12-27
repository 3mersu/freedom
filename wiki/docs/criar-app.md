# Criar um app Freedom

Qualquer app Android pode aparecer no menu do Freedom, e qualquer pessoa pode publicar apps para os
outros instalarem — sem pedir autorização.

## Aparecer no menu

Adicione este `intent-filter` à activity que deve abrir pelo Freedom:

```xml
<activity android:name=".MainActivity" android:exported="true">
    <intent-filter>
        <action android:name="com.arend.freedom.action.APP" />
        <category android:name="android.intent.category.DEFAULT" />
    </intent-filter>
    <meta-data
        android:name="com.arend.freedom.CATEGORY"
        android:value="utilities" />
</activity>
```

Categorias válidas: `info_gathering`, `web`, `passwords`, `wireless`, `network`, `utilities`,
`system`, `other`.

É só isso: o launcher acha o app sozinho, sem permissão extra. Apps com pacote `com.arend.*` também
aparecem automaticamente.

## Usar o visual do Freedom

Dentro deste repositório, dependa de `:core` e embrulhe a sua UI em `FreedomTheme { … }`. As cores vêm
do tema ativo, então o seu app segue a escolha do usuário sozinho. Veja
[Temas e personalização](temas.md).

## Publicar seu próprio catálogo

Publique um **catálogo** (um JSON por HTTPS — release do GitHub, GitHub Pages, qualquer host estático) e
as pessoas adicionam o link em **Instalador → Catálogos da comunidade…**:

```json
{
  "format": 1,
  "name": "Ferramentas da Ana",
  "apps": [
    {
      "id": "notes",
      "package": "io.ana.notes",
      "name": { "en": "Notes", "pt": "Notas" },
      "description": { "en": "Quick notes", "pt": "Notas rápidas" },
      "category": "utilities",
      "version": 3,
      "icon": "https://github.com/ana/notes/raw/main/icon.png",
      "apk": "https://github.com/ana/notes/releases/download/v3/notes.apk"
    }
  ]
}
```

- `version` é o `versionCode` do seu APK; quando sobe, o instalador oferece a atualização.
- `icon` (opcional) é um link `https://` para um PNG quadrado (192×192 basta), de até 1 MB.
- `category` usa os ids do menu (lista acima).
- **Regras que o instalador aplica:** links de APK têm de ser `https://`; pacotes começando com
  `com.arend.freedom.` são reservados aos apps oficiais e são ignorados; apps da comunidade nunca são
  "obrigatórios" nem pré-selecionados numa primeira instalação.
- Os usuários veem seus apps em **Community apps**, com o `name` do seu catálogo e um aviso de que o
  Freedom não os revisa.

## Página de ajuda na wiki

Os apps oficiais seguem a convenção de ter a própria página de ajuda nesta wiki em
`/apps/<id>/` (o mesmo `id` do catálogo). É esse endereço que o botão de **Ajuda** dentro de cada app
abre: passe `helpId = "<id>"` ao `ToolScreen` e o botão aparece no topo da tela. Ao criar um app oficial,
crie também a página dele em `wiki/docs/apps/<id>.md`.
