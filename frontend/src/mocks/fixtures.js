const point = (id, stationId, connectorType, powerKw, pricePerKwh, available = true) =>
  ({ id, stationId, connectorType, powerKw, pricePerKwh, currency:'TRY', available, status:available?'AVAILABLE':'OUT_OF_SERVICE' });
export const stations = [
  {id:1,name:'Bosphorus Charging Hub',address:'Karaköy Waterfront',city:'Istanbul',latitude:41.023,longitude:28.975,chargingPoints:[point(101,1,'TYPE_2',22,7.5),point(102,1,'CCS',120,10.25),point(103,1,'CHADEMO',50,8.75,false)]},
  {id:2,name:'Moda Park & Charge',address:'Moda Avenue',city:'Istanbul',latitude:40.98,longitude:29.03,chargingPoints:[point(104,2,'TYPE_2',11,6.75)]},
  {id:3,name:'Eymir Fast Charge',address:'Oran Boulevard',city:'Ankara',latitude:39.86,longitude:32.86,chargingPoints:[point(105,3,'CCS',150,11)]}
];
export const points = stations.flatMap(s=>s.chargingPoints);
export const firstIds = {user:10, foreign:11, reservation:201, session:301, bill:401};
