# Asset credits

Pocket OS's growth worlds (Botanical Forest, Living Aquarium, Farmstead) and their weekly recap stories use sprites from three licensed packs. The packs are not stored in this repository. A build step prepares them from a private store, and the APK and Pocket Hub contain the prepared sprites. Backgrounds, fences, hay, barns, ponds, flowers and mushrooms are drawn by Pocket OS itself.

Status key: **Verified** means the licence text was read from the pack. **Unverified** means the file or the creator could not be confirmed.

## Packs

| Pack | Creator | Source | Licence | Attribution | Status |
|---|---|---|---|---|---|
| Seedgrown (free v1) | Kestrelworks | https://kestrelworks.itch.io | Free to use in personal and commercial projects, and free to edit. Do not resell or re-upload the sprites as an asset pack. | Credit to "Kestrelworks" welcome, not required. | Verified (pack README) |
| Pixel Farm Animals Sprites v1.0 | reodesuxz | Not recorded in the pack. Creator name and copyright are in its LICENSE.txt. | Use in personal and commercial projects, and modification, permitted. Redistributing the asset files, modified or unmodified, is not permitted. Do not use for AI training. | "Pixel Farm Animals Sprites by reodesuxz" (credit appreciated, not required). | Verified (LICENSE.txt) |
| Fish aquarium pack | Not recorded | Not recorded | Not recorded. The pack has no licence file. | Not recorded | **Unverified.** Purchased by the project owner; the purchase terms are not in the pack. |

## Usage in Pocket OS

- **Botanical Forest:** oak, pine, bush and rock sprites from Seedgrown, in four seasons and three growth stages.
- **Living Aquarium:** fish and aquatic plant sprites from the fish aquarium pack (35 files, including fish such as Angelfish, Danio and Axolotl, and aquarium plants).
- **Farmstead:** animal sprites from Pixel Farm Animals (cattle, sheep and goats, swine, horses, poultry, pets and critters, including young animals and eggs).

Sprite files are copied or cropped from the packs and converted for the S4 E-Ink panel. Pixel art is not resampled. The mapping from each sprite to its pack is in `tools/world/prepare_world_assets.py`.

## Open items before public release

1. **Fish aquarium pack:** the creator, source and licence are unknown. Confirm the purchase terms and credit wording, or remove these sprites from the build.
2. **Pixel Farm Animals:** the licence forbids redistributing the asset files. Confirm with the creator whether shipping prepared sprites inside the APK counts as redistribution. If not, remove these sprites from the build.
3. **Pack source URLs:** the Pixel Farm Animals and fish pack source URLs are not recorded in the packs.

Until items 1 and 2 are resolved, do not describe these packs as fully cleared for public distribution.
