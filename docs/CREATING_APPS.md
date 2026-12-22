# Creating a Freedom app

Any Android app can show up in the Freedom menu. Add this to the activity that should open:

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

Categories: `info_gathering`, `web`, `passwords`, `wireless`, `network`, `utilities`, `system`, `other`.

That's it. The launcher finds the app automatically, no extra permission needed.

## Using the Freedom look

Inside this repository, depend on `:core` and wrap your UI in `FreedomTheme { … }`.
Colors come from the active theme, so your app follows the user's choice automatically.

## Shared Freedom folder

`/storage/emulated/0/Freedom/` holds:

| Folder | Contents |
|---|---|
| `home/` | the terminal's home (`~`) |
| `themes/<name>/theme.json` | custom themes |
| `wallpapers/` | wallpapers; set `config/wallpaper` to a file name, or name one `current.jpg` |
| `config/` | small text settings (`theme`, `wallpaper`, …) |

## theme.json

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

Missing keys fall back to the default "eagle" theme.
Then `theme <name>` in the terminal, or "Theme" in the launcher menu, switches to it.

## Publishing your own catalog

Anyone can share Freedom apps without asking us: publish a catalog and people add its link in
**Installer > Community catalogs…**. A catalog is one JSON file served over HTTPS (a GitHub
release, GitHub Pages, any static host):

```json
{
  "format": 1,
  "name": "Ana's tools",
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

- `version` is your APK's `versionCode`; when it goes up, the installer offers the update.
- `icon` (optional) is an `https://` link to a square PNG (192×192 is enough), at most 1 MB. The
  store shows it before the app is installed; without it, the app gets a tile with its initial.
- `category` uses the menu ids: `info_gathering`, `web`, `passwords`, `wireless`, `network`,
  `utilities`, `system`, `other`.
- Rules the installer enforces: APK links must be `https://`; package names starting with
  `com.arend.freedom.` are reserved for official apps and are skipped; community apps are never
  "required" and are never pre-selected for a first install.
- Users see your apps under **Community apps**, with your catalog's `name`, and a reminder that
  Freedom does not review them.
- To show up in the Freedom menu, follow the contract at the top of this guide (or use a
  `com.arend.*` package name).
