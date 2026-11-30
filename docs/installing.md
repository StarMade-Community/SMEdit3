# Installing & updating

Download SMEdit from the
[latest GitHub release](https://github.com/StarMade-Community/SMEdit3/releases/latest).
The installers bundle their own Java runtime, so you don't need Java installed.

| Platform | Download | Installs to |
|---|---|---|
| Windows | `SMEdit-<version>.msi` | `C:\Program Files\SMEdit` (you can choose) |
| macOS (Apple Silicon) | `SMEdit-<version>.dmg` | `/Applications/SMEdit.app` |
| Linux (Debian/Ubuntu) | `smedit_<version>_amd64.deb` | `/opt/smedit` |
| Anything else, incl. Intel Macs | `SMEdit-<version>.jar` | wherever you put it |

You also need a **StarMade installation**. SMEdit reads block definitions and
textures from it. See [First launch](getting-started.md#first-launch).

## Windows

Run the `.msi` and follow the installer. It adds a Start-menu entry and a
desktop shortcut.

!!! note "SmartScreen warning"
    The installer isn't code-signed yet, so Windows may show
    *"Windows protected your PC"*. Click **More info → Run anyway**.

## macOS

Open the `.dmg` and drag **SMEdit** into **Applications**.

!!! note "\"SMEdit can't be opened\""
    The app isn't signed or notarized yet, so macOS blocks the first launch.
    Try to open it once, then go to **System Settings → Privacy & Security**,
    scroll down and click **Open Anyway**. You only need to do this once.

The `.dmg` is built for Apple Silicon. On an Intel Mac, use the jar.

## Linux

```bash
sudo apt install ./smedit_*_amd64.deb
```

SMEdit then appears in your application menu under **Development**. You can
also run `/opt/smedit/bin/SMEdit` directly.

## Jar (any platform)

The jar needs **Java 25** or newer installed. Run it with a large heap, because
big blueprints use a lot of memory:

```bash
java -Xmx8g -jar SMEdit-<version>.jar
```

## Updating

SMEdit checks GitHub for a newer release each time it starts, and you can check
any time with **Help → Check for Updates…**. When a newer release is
available, it asks whether to install it:

1. Click **Yes**. Save your work first: SMEdit restarts once the download
   finishes, and anything unsaved is lost.
2. A progress window shows the download. Editing is paused while it runs.
3. SMEdit closes, installs the update and starts again on the new version.

Depending on how you installed SMEdit:

- **Windows** shows an administrator (UAC) prompt for the installer.
- **Linux** asks for your password to install the `.deb`.
- **macOS** and the **jar** need no prompt; the app or jar is replaced in place.
  The jar restarts with the same memory and other Java options it was started
  with.

If the install fails or you cancel the admin prompt, SMEdit restarts on the
version you already had. The update log is in your temp folder, in a
directory named `smedit-update…`, as `update.log`.

!!! tip "Updating by hand"
    You can always install a newer release over the old one: download it from
    the releases page and install it the same way as the first time. Your
    settings are kept.

Builds you run from source (`./gradlew run`) never check for updates.

## Reporting a bug

Use **Help → Report a Bug…**. If SMEdit hits an unexpected error, it offers the
same dialog by itself.

**Report on GitHub** opens a new issue with your SMEdit version, OS and Java
version (and the error, if there was one) already filled in, and opens your
log folder. Drag the log file into the issue: `SMEdit0.log` is the current
session and `SMEdit1.log` the previous one. GitHub needs an account to file
an issue.

The logs are in `<your StarMade folder>/third-party/SMEdit/Logs`.

## Uninstalling

- **Windows:** Settings → Apps → SMEdit → Uninstall.
- **macOS:** drag `/Applications/SMEdit.app` to the Trash.
- **Linux:** `sudo apt remove smedit`
- **Jar:** delete the jar.

Settings are stored in `~/.josm` in your home folder; delete it to reset
SMEdit completely.
