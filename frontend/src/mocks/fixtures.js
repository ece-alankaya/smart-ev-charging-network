const point = (id, stationId, connectorType, powerKw, pricePerKwh, available = true) =>
  ({ id, stationId, connectorType, powerKw, pricePerKwh, currency:'TRY', available, status:available?'AVAILABLE':'OUT_OF_SERVICE' });
export const stations = [
  {id:1,name:'Levent Hotel Charging Station',address:'Büyükdere Caddesi, Levent, Beşiktaş',city:'Istanbul',latitude:41.079,longitude:29.014,chargingPoints:[point(101,1,'TYPE_2',22,7.5),point(102,1,'CCS',120,10.25),point(103,1,'CHADEMO',50,8.75,false)]},
  {id:2,name:'Moda Park & Charge',address:'Moda Sahil Parkı, Kadıköy',city:'Istanbul',latitude:40.979,longitude:29.026,chargingPoints:[point(104,2,'TYPE_2',11,6.75)]},
  {id:3,name:'Ataşehir Shopping Mall Charging Station',address:'Barbaros Mahallesi, Batı Ataşehir',city:'Istanbul',latitude:40.993,longitude:29.102,chargingPoints:[point(105,3,'CCS',150,11)]}
];
export const points = stations.flatMap(s=>s.chargingPoints);
export const firstIds = {user:10, foreign:11, reservation:201, session:301, bill:401};
