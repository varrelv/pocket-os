# Pocket OS

<p align="center">
  <img src="docs/img/readme/home.png" alt="Pocket OS running on the XTEINK S4" width="260">
</p>

<p align="center">
  <strong>A little more out of your XTEINK S4.</strong><br>
  A reading-first experience, with the flexibility of Android.
</p>

Pocket OS started with a simple thought: what if we could get a little more out of the XTEINK S4?

The S4 is a small, pocketable E-Ink device that makes reading feel wonderfully intentional. Beneath that simple reading experience, however, is an Android foundation with room to do more.

Pocket OS explores that possibility without losing sight of why we bought the device in the first place. Reading comes first. Everything else should make the experience a little more useful, personal and enjoyable — not turn it into another smartphone.

<p align="center">
  <img src="docs/img/readme/library.png" alt="Pocket OS library screen" width="220">
  <img src="docs/img/readme/productivity.png" alt="Pocket OS productivity screen" width="220">
  <img src="docs/img/readme/focus.png" alt="Pocket OS focus timer" width="220">
</p>

---

## The idea

**Read something. Write something down. Get something done. Keep growing.**

Pocket OS is built around four ideas:

| | Pillar | What it means |
|---|---|---|
| **READ** | Your reading space | Your library, reading history, progress and insights. |
| **CREATE** | Your everyday workspace | Notes, checklists, tasks and focused work. |
| **GROW** | Your little world | A virtual world that develops alongside your reading and focus habits. |
| **CONNECT** | Your local companion | Pocket Hub brings supported content to another screen on the same Wi-Fi. |

## Take a closer look

### READ — Make room for reading

Your reading experience remains at the heart of Pocket OS.

- A book library with gallery and list views.
- Book covers and reading metadata.
- Reading history and progress.
- Reading Insights: Today, Stats, Calendar, Books and Growth.
- Choose your preferred default reader.
- Native XTEINK reader support, with KOReader as an optional choice.

<p align="center">
  <img src="docs/img/readme/library.png" alt="My Library" width="230">
  <img src="docs/img/readme/reading-insights.png" alt="Today's Reading Insights" width="230">
</p>

### CREATE — Keep your thoughts close

A small space for the things you want to remember, organise or finish.

- Notes with folders and tags.
- Checklists and To-Do lists.
- Focus timer and session history.

<p align="center">
  <img src="docs/img/readme/notes.png" alt="Notes" width="230">
  <img src="docs/img/readme/checklist.png" alt="Checklist" width="230">
  <img src="docs/img/readme/focus.png" alt="Focus timer" width="230">
</p>

### GROW — Let progress take shape

Your reading and completed Focus sessions contribute to a growing virtual world. Choose the environment that feels most like yours.

<p align="center">
  <img src="docs/img/readme/growth-worlds.png" alt="The three Pocket OS Growth worlds: Botanical Forest, Living Aquarium and Farmstead" width="100%">
</p>

- **Botanical Forest** — A clearing grows into a flourishing forest. Each tree keeps its identity as it grows.
- **Living Aquarium** — Plants, fish species, shrimp and snails gather into a thriving ecosystem.
- **Farmstead** — New residents arrive and young animals grow up on your farm.

All three themes share the same underlying progression. Switching themes changes the world you see, not your accumulated progress. Weekly recaps turn your progress into a shareable story.

<p align="center">
  <img src="docs/img/readme/growth-theme-selection.png" alt="Growth theme selection in Pocket OS" width="230">
  <img src="docs/img/readme/pocket-hub-world.png" alt="A view of the Botanical Forest world in Pocket Hub" width="230">
  <img src="docs/img/readme/growth-weekly-recap.png" alt="A weekly Growth recap" width="230">
</p>

*The world illustrations above are enlarged crops of the actual starting previews shown in Pocket OS's Growth Theme selection screen.*

### CONNECT — Your device, beyond its screen

Pocket Hub is an on-demand local web companion. Connect your phone or computer to your XTEINK S4 over the same Wi-Fi network to access supported content, including:

- Library and reading information.
- Highlights and notes.
- Tasks and checklists.
- Focus sessions.
- Files and Growth stories.

Pocket Hub runs locally on your device. It does not require a cloud account or automatically upload your data.

<p align="center">
  <img src="docs/img/readme/pocket-hub-library.png" alt="Pocket Hub library in a mobile browser" width="250">
  <img src="docs/img/readme/pocket-hub-world.png" alt="Pocket Hub world and quick actions" width="250">
</p>

## Device compatibility

Pocket OS is designed specifically for the **XTEINK S4**.

| Specification | Details |
|---|---|
| Device | XTEINK S4 |
| Android | 11 |
| Display | 480 × 800, 219 dpi, E-Ink |
| Architecture | ARM 32-bit (`armeabi-v7a`) |
| Installation | APK sideload; Google Play is not required |

Other Android devices are not currently supported or tested.

## Installation

1. Visit the [GitHub Releases](https://github.com/varrelv/pocket-os/releases) page.
2. Download **`pocket-os-v1.0.0.apk`** from the v1.0.0 release.
3. Allow installation from your chosen source if prompted.
4. Install and open Pocket OS on your XTEINK S4.
5. Follow the first-run setup.

Google Play is not required.

## Reader compatibility

Pocket OS complements the native XTEINK reading experience rather than replacing it.

- **Native XTEINK reader:** Works independently and remains available.
- **KOReader:** Optional. Pocket OS can download the official stable release and hand it to Android's installer. Installation requires your confirmation.
- **Other Android readers:** Compatible apps can be opened, but automatic reading-data synchronisation is not guaranteed.

Pocket OS can read compatible reader-generated history and statistics. It does not modify your reading data.

## Privacy and local data

Pocket OS is designed to keep your personal activity on your device.

- Notes, tasks, focus sessions and preferences are stored locally.
- Compatible reading data is read rather than modified.
- All-files access allows Pocket OS to locate books and compatible reading history.
- Install-apps permission is used for KOReader installation, only when you choose to install it.
- Pocket Hub communicates directly with your device over the same Wi-Fi network.
- No cloud account or automatic cloud upload is required.

## Known limitations

- The vendor Settings screen can appear clipped when opened from Pocket OS. Deep links are available as a workaround.
- KOReader installation depends on the official release layout and checksum verification.
- Pocket Hub is designed for devices connected to the same Wi-Fi network.

## A personal project

Pocket OS is a personal project born from curiosity, experimentation and the desire to make a device I enjoy using even more useful.

It's not a commercial product or a claim that the XTEINK S4 needs fixing. It's simply one way of exploring what the device can become.

If you find something useful, spot something that could be better or want to contribute, you're very welcome.

## Contributing and feedback

Found a bug or have an idea? [Open an issue](https://github.com/varrelv/pocket-os/issues). Please include your XTEINK S4 software version, what you did, what you expected and what happened. Pull requests are welcome.

## Credits and licences

Pocket OS is a fork of [inkOS](https://github.com/gezimos/inkOS) by gezimos, licensed under the **GNU General Public License v3.0 (GPL-3.0)**. Pocket OS retains the applicable upstream licence and attribution.

Growth world artwork uses third-party assets. See [ASSET_CREDITS.md](ASSET_CREDITS.md) for creators, licences and attribution details, including Seedgrown (Kestrelworks), Pixel Farm Animals (reodesuxz) and the Aquarium Fish/Plants Pack (xCookiekin).

For more project information, see [POCKET_OS.md](POCKET_OS.md) and [CHANGELOG.md](CHANGELOG.md).

You can support the project on [Ko-fi](https://ko-fi.com/varrelvendira).

---

<p align="center"><strong>Made with curiosity.</strong><br><a href="https://github.com/varrelv/pocket-os">github.com/varrelv/pocket-os</a></p>
