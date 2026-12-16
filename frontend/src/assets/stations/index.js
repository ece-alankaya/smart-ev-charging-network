import levent from './levent-hotel.jpg';
import moda from './moda-coast.webp';
import atasehir from './atasehir-mall.jpg';
import fallback from './default-station.webp';

const stationImages = new Map([
  ['levent-hotel', { src: levent, alt: 'Electric car plugged into a charger at a modern hotel parking entrance' }],
  ['moda-coast', { src: moda, alt: 'Representative EV charging area near the Moda coast' }],
  ['atasehir-mall', { src: atasehir, alt: 'Electric car plugged into a charging unit in an indoor shopping mall parking garage' }]
]);

// The current API provides imageKey; stable seed IDs also support older responses.
const seedImageKeys = new Map([[1, 'levent-hotel'], [2, 'moda-coast'], [3, 'atasehir-mall']]);
const defaultImage = { src: fallback, alt: 'Representative EV charging point in a landscaped setting' };

export function imageForStation(station) {
  const key = station.imageKey || seedImageKeys.get(Number(station.id));
  return stationImages.get(key) ?? defaultImage;
}
