INSERT INTO stations (id, name, city, address, latitude, longitude, image_key) VALUES
(1, 'Levent Hotel Charging Station', 'Istanbul', 'Büyükdere Caddesi, Levent, Beşiktaş', 41.081500, 29.011000, 'levent-hotel'),
(2, 'Moda Park & Charge', 'Istanbul', 'Moda Sahil Parkı, Kadıköy', 40.985000, 29.028500, 'moda-coast'),
(3, 'Ataşehir Shopping Mall Charging Station', 'Istanbul', 'Barbaros Mahallesi, Batı Ataşehir', 40.992300, 29.124400, 'atasehir-mall');

SELECT setval('stations_id_seq', (SELECT MAX(id) FROM stations));

INSERT INTO charging_points (id, station_id, connector_type, power_kw, status, price_per_kwh, currency) VALUES
(101, 1, 'TYPE_2', 22.00, 'AVAILABLE', 7.50, 'TRY'),
(102, 1, 'CCS', 120.00, 'AVAILABLE', 10.50, 'TRY'),
(103, 1, 'CCS', 150.00, 'AVAILABLE', 11.00, 'TRY'),
(104, 2, 'TYPE_2', 22.00, 'AVAILABLE', 7.50, 'TRY'),
(105, 3, 'CCS', 180.00, 'AVAILABLE', 11.00, 'TRY');

SELECT setval('charging_points_id_seq', (SELECT MAX(id) FROM charging_points));