# Roadmap

1. **Base** ✓ repository, modules, `core`, CI that publishes APKs.
2. **Launcher MVP** ✓ home screen, top panel, filtered menu, add Android apps, immersive mode, exit Freedom.
3. **Terminal MVP** ✓ built-in commands + Freedom commands.
4. **Settings** ✓ (`com.arend.freedom.settings`): themes, wallpapers, language, visible apps, updates, System information, exit Freedom.
5. **Installer** ✓ (`com.arend.freedom.installer`): language → license → app selection from `repo/index.json` →
   theme/wallpaper → shows required vs. free storage → download + install → set Freedom as home.
6. **Tools** ✓: hashes, text editor, file manager, web-app wrapper.
7. **Desktop** ✓: icons, folders, taskbar pins, widgets (clock, system monitor, quick note), 8 themes, 6 built-in wallpapers.
8. **Extras**: optional lock screen ✓, Termux integration ✓ (`tx` in the terminal), bootable USB writer ✓ (`tools/usbwriter`).

## Easter eggs

- **Settings > System information > Version number**: tapping it 5 times shows
  *"If I don't even listen to my imaginary friend, why should I listen to yours?"*
