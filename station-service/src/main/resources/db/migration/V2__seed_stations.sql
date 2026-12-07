INSERT INTO stations (id, name, city, address, latitude, longitude, image_key) VALUES
(1, 'Voltline Karaköy Hub', 'Istanbul', 'Kemankeş Karamustafapaşa, Beyoğlu/İstanbul', 41.022500, 28.976500, 'karakoy'),
(2, 'Voltline Moda Station', 'Istanbul', 'Caferağa, Moda Cd., Kadıköy/İstanbul', 40.985000, 29.028500, 'moda'),
(3, 'Voltline Eymir Park', 'Ankara', 'Oran, Eymir Gölü Yolu, Çankaya/Ankara', 39.826000, 32.832000, 'eymir');

SELECT setval('stations_id_seq', (SELECT MAX(id) FROM stations));

INSERT INTO charging_points (id, station_id, connector_type, power_kw, status, price_per_kwh, currency) VALUES
(101, 1, 'TYPE_2', 22.00, 'AVAILABLE', 7.50, 'TRY'),
(102, 1, 'CCS', 120.00, 'AVAILABLE', 10.50, 'TRY'),
(103, 2, 'TYPE_2', 22.00, 'AVAILABLE', 7.50, 'TRY'),
(104, 2, 'CHADEMO', 50.00, 'OUT_OF_SERVICE', 9.00, 'TRY'),
(105, 3, 'CCS', 180.00, 'AVAILABLE', 11.00, 'TRY');

SELECT setval('charging_points_id_seq', (SELECT MAX(id) FROM charging_points));