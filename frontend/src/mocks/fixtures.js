const point = (id, stationId, connectorType, powerKw, pricePerKwh) =>
  ({ id, stationId, connectorType, powerKw, pricePerKwh, currency:'TRY', available:true, status:'AVAILABLE' });

// Keep in sync with Station Service's V2__seed_stations.sql.
export const stations = [
  {id:1,name:'Levent Hotel Charging Station',address:'Büyükdere Caddesi, Levent, Beşiktaş',city:'Istanbul',latitude:41.081500,longitude:29.011000,imageKey:'levent-hotel',chargingPoints:[point(101,1,'TYPE_2',22,7.50),point(102,1,'CCS',120,10.50),point(103,1,'CCS',150,11.00)]},
  {id:2,name:'Moda Park & Charge',address:'Moda Sahil Parkı, Kadıköy',city:'Istanbul',latitude:40.985000,longitude:29.028500,imageKey:'moda-coast',chargingPoints:[point(104,2,'TYPE_2',22,7.50)]},
  {id:3,name:'Ataşehir Shopping Mall Charging Station',address:'Barbaros Mahallesi, Batı Ataşehir',city:'Istanbul',latitude:40.992300,longitude:29.124400,imageKey:'atasehir-mall',chargingPoints:[point(105,3,'CCS',180,11.00)]}
];
export const points = stations.flatMap(s=>s.chargingPoints);
export const firstIds = {user:10, foreign:11, reservation:201, session:301, bill:401};
