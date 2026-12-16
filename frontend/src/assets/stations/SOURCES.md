# Station image sources

The local assets are generated representative charging-site illustrations, not photographs of verified facilities. The current station cards use the following images, aligned with Station Service's seed IDs and image keys:

| File | Station ID / imageKey | Representative subject |
| --- | --- | --- |
| levent-hotel.jpg | 1 / levent-hotel | Charging at a hotel parking entrance |
| moda-coast.webp | 2 / moda-coast | A landscaped EV car park separated from the Moda waterfront promenade |
| atasehir-mall.jpg | 3 / atasehir-mall | Charging in an indoor shopping mall parking garage |
| default-station.webp | Fallback | Generic landscaped EV charging point |

The hotel and mall images are JPEG; the Moda and default images are 960 × 540 WebP. CSS displays all four in a 16:9 card with cropping. The mapping in `index.js` uses the API's `imageKey` first, with a seed-ID fallback when the key is absent.

Legacy `karakoy-bosphorus.webp` and `eymir-lake.webp` are earlier ImageGen illustrations retained in the source tree; they are no longer displayed on station cards.
