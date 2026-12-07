# Asset credits

Pocket OS's growth worlds (Botanical Forest, Living Aquarium, Farmstead) and their weekly recap stories use sprites from three packs. The packs are not stored in this repository. A build step prepares them from a private store, and the APK and Pocket Hub contain the prepared sprites. Backgrounds, fences, hay, barns, ponds, flowers and mushrooms are drawn by Pocket OS itself.

Status key: **Verified** means the licence text was read from the pack. **Unverified** means the file or the creator could not be confirmed.

## Packs

| Pack | Creator | Source | Licence | Attribution | Status |
|---|---|---|---|---|---|
| Seedgrown (free v1) | Kestrelworks | https://kestrelworks.itch.io (from pack README) | Free to use in personal and commercial projects, and free to edit. Do not resell or re-upload the sprites as an asset pack. | Credit to "Kestrelworks" welcome, not required. | Verified (pack README) |
| Pixel Farm Animals Sprites v1.0 | reodesuxz | Owner-supplied listing (itch.io). Copyright line is in the pack's LICENSE.txt. 49 sprites: cattle, swine, sheep and goats, horses and llamas, pets, poultry, critters. | Use in personal and commercial projects, and modification, permitted. Redistributing the asset files, modified or unmodified, is not permitted. Do not use for AI training. | "Pixel Farm Animals Sprites by reodesuxz" (credit appreciated, not required). | Verified (LICENSE.txt) |
| Aquarium Fish/Plants Pack | xCookiekin | Owner-supplied listing (itch.io) | Owner-supplied terms: commercial, non-commercial, personal use and modification allowed. **Redistribution, AI-generator use and NFT/crypto use are prohibited.** The pack has no licence file. | Credit encouraged, not required. | Terms owner-supplied, not verified from the pack. **Conflict risk:** shipping the sprites inside a public APK may count as redistribution. |

## Usage in Pocket OS

- **Botanical Forest:** oak, pine, bush and rock sprites from Seedgrown, in four seasons and three growth stages.
- **Living Aquarium:** fish and plant sprites from the Aquarium Fish/Plants Pack (35 files, including Angelfish, Danio and Axolotl, and aquarium plants).
- **Farmstead:** animal sprites from Pixel Farm Animals (cattle, sheep and goats, swine, horses, poultry, pets and critters, including young animals and eggs).

Sprite files are copied or cropped from the packs and converted for the S4 E-Ink panel. Pixel art is not resampled. The mapping from each sprite to its pack is in `tools/world/prepare_world_assets.py`.

## Permission

The project owner reports written permission from the creators of Pixel Farm Animals (reodesuxz) and the Aquarium Fish/Plants Pack (xCookiekin) to ship these sprites in the app. The written permission is held by the owner and is not in this repository.

## Open items before public release

1. **Aquarium Fish/Plants Pack:** its listed terms prohibit redistribution. Owner reports permission; keep a copy of the written permission with the project records.
2. **Pixel Farm Animals:** the licence forbids redistributing the asset files. Owner reports permission; keep a copy of the written permission with the project records.
3. **Source URLs:** the listing URLs for Pixel Farm Animals and the Aquarium pack are owner-supplied and should be checked against the live pages before publishing.

Until the written permissions are filed, do not describe these packs as fully cleared for public distribution.
