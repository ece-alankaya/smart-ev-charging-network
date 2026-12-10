import levent from './levent-hotel.jpg';
import moda from './moda-coast.webp';
import atasehir from './atasehir-mall.jpg';
import fallback from './default-station.webp';

const stationImages = new Map([
  ['Levent Hotel Charging Station', { src: levent, alt: 'Electric car plugged into a charger at a modern hotel parking entrance' }],
  ['Moda Park & Charge', { src: moda, alt: 'Representative view of the Moda coast, with a seaside promenade and green space' }],
  ['Ataşehir Shopping Mall Charging Station', { src: atasehir, alt: 'Electric car plugged into a charging unit in an indoor shopping mall parking garage' }]
]);

const defaultImage = { src: fallback, alt: 'Representative EV charging point in a landscaped setting' };

export function imageForStation(name) {
  return stationImages.get(name) ?? defaultImage;
}
