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
