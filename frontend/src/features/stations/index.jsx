import { useState } from 'react';
import { useParams } from 'react-router-dom';
import { imageForStation } from '../../assets/stations';
import { Action, Badge, Card, DataView, Empty, Field, Heading } from '../../components/ui';
import { useResource } from '../../hooks/data';
import { money } from '../../utils/time';
const connectors = ['TYPE_2', 'CCS', 'CHADEMO'];
const connectorLabel = value => value === 'TYPE_2' ? 'Type 2' : value;
export function Stations() {
  const [location, setLocation] = useState(''), [connector, setConnector] = useState('');
  const [minimum, setMinimum] = useState(''), [available, setAvailable] = useState(false);
  const [criteria, setCriteria] = useState({ query: '', connector: '', minimum: 0, available: false });
  const resource = useResource('/api/stations' + (criteria.query ? '?' + criteria.query : ''));
  function apply(event) {
    event.preventDefault();
    const params = new URLSearchParams();
    if (location.trim()) params.set('location', location.trim());
    if (connector) params.set('connectorType', connector);
    if (available) params.set('available', 'true');
    setCriteria({ query: params.toString(), connector, minimum: Number(minimum), available });
  }
  return <><Heading title="Stations" description="Find the right charging point for your next trip."/>
    <Card><form className="filters" onSubmit={apply}>
      <Field label="Location" value={location} onChange={e=>setLocation(e.target.value)} placeholder="City, name or address"/>
      <Field label="Connector"><select value={connector} onChange={e=>setConnector(e.target.value)}><option value="">All connectors</option>{connectors.map(c=><option key={c} value={c}>{connectorLabel(c)}</option>)}</select></Field>
      <Field label="Minimum power (kW)" type="number" min="0" value={minimum} onChange={e=>setMinimum(e.target.value)}/>
      <label className="check"><input type="checkbox" checked={available} onChange={e=>setAvailable(e.target.checked)}/> In service only</label>
      <button className="button">Apply filters</button>
    </form></Card>
    <DataView resource={resource}>{items => {
      const filtered = items.map(station => ({ ...station, matching: station.chargingPoints.filter(p =>
        (!criteria.connector || p.connectorType === criteria.connector) && (!criteria.available || p.available) && p.powerKw >= criteria.minimum) }))
        .filter(station => station.matching.length || (!criteria.minimum && !criteria.connector && !criteria.available));
      return filtered.length ? <div className="grid three">{filtered.map(s => <Card key={s.id} className="station-card">
        <img className="station-art" {...imageForStation(s.name)} width={960} height={540}
          loading="lazy" decoding="async" />
        <h3>{s.name}</h3><p>{s.address}, {s.city}</p><p>{s.matching.length} matching charging points</p>
        <Action to={'/stations/'+s.id} secondary>View station ↗</Action></Card>)}</div> : <Empty title="No stations match">Try changing your filters.</Empty>;
    }}</DataView>
  </>;
}
export function StationDetail() {
  const { id } = useParams();
  const root = '/api/stations/' + encodeURIComponent(id);
  const station = useResource(root), points = useResource(root + '/charging-points');
  return <DataView resource={station}>{s => <><Heading title={s.name} description={s.address + ', ' + s.city} action={<Action to="/stations" secondary>All stations</Action>}/>
    <h2>Charging points</h2><p className="muted">Technical availability is separate from time-slot availability.</p>
    <DataView resource={points}>{rows => rows.length ? <div className="grid three">{rows.map(p => <Card key={p.id}>
      <div className="list-row"><h3>Point {p.id}</h3><Badge value={p.status}/></div>
      <p>{connectorLabel(p.connectorType)} · {p.powerKw} kW</p><p>{money(p.pricePerKwh,p.currency)} / kWh</p>
      {p.available && <Action to={'/reservations/new?point='+p.id}>Select charging point</Action>}
    </Card>)}</div> : <Empty title="No charging points"/>}</DataView></>}</DataView>;
}
