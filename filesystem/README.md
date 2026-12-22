# Default Freedom filesystem

The default `Freedom/` folder that ships with the system: the web apps and wallpapers a fresh
install starts with. CI packs this into one zip per language and publishes them next to the APKs on
the `nightly` release; the installer downloads the one for the chosen language and extracts it into
`/storage/emulated/0/Freedom`, never overwriting a file the user already has.

```
filesystem/
  base/Freedom/          shared across languages
    wallpapers/          the default wallpapers (loaded straight from the folder)
    webapps/<slug>/
      icon.png           the web app's icon
    home/Desktop/        empty (the desktop lives here)
    themes/              empty
  lang/
    en/webapps/<slug>/package.info   name, url, tags
    pt/webapps/<slug>/package.info   name, url, tags
```

Each `package.info` is plain `key=value` lines:

```
name=CTF Time
url=https://ctftime.org/
tags=ctftime, ctf, capture_the_flag, ...
```

App **names stay in English** in both languages. Tags are the project's own curated set and are the
same in both builds for now; the Portuguese build may add translations later without removing any.
Build the bundles locally with `bash .github/scripts/filesystem.sh` (writes
`dist/freedom-fs-en.zip` and `dist/freedom-fs-pt.zip`).
