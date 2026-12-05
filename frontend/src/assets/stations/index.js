import bosphorus from './karakoy-bosphorus.webp';
import moda from './moda-coast.webp';
import eymir from './eymir-lake.webp';
import fallback from './default-station.webp';

const stationImages = new Map([
  ['Bosphorus Charging Hub', { src: bosphorus, alt: 'Representative view of the Karaköy waterfront and a ferry on the Bosphorus' }],
  ['Moda Park & Charge', { src: moda, alt: 'Representative view of the Moda coast, with a seaside promenade and green space' }],
  ['Eymir Fast Charge', { src: eymir, alt: 'Representative view of Lake Eymir surrounded by woodland and hills' }]
]);

const defaultImage = { src: fallback, alt: 'Representative EV charging point in a landscaped setting' };

export function imageForStation(name) {
  return stationImages.get(name) ?? defaultImage;
}
