import { Component } from 'react';
import { Route, Routes, useLocation } from 'react-router-dom';
import { AuthProvider, Protected } from './app/auth';
import { Layout } from './components/Layout';
import { Action, Empty, ToastProvider } from './components/ui';
import { AuthPage } from './features/auth';
import { Dashboard } from './features/dashboard';
import { Stations, StationDetail } from './features/stations';
import { NewReservation, ReservationDetail, Reservations } from './features/reservations';
import { ChargingDetail, ChargingHistory, StartCharging } from './features/charging';
import { BillDetail, Bills, PendingBill } from './features/billing';
class ErrorBoundary extends Component {
  state = { failed: false };
  static getDerivedStateFromError() { return { failed: true }; }
  render() { return this.state.failed ? <main><Empty title="Something went wrong"><Action to="/">Go to overview</Action></Empty></main> : this.props.children; }
}
export default function App() {
  const location=useLocation();
  return <AuthProvider><ToastProvider><ErrorBoundary key={location.pathname}><Routes>
    <Route path="/login" element={<AuthPage key="login"/>}/><Route path="/register" element={<AuthPage key="register" register/>}/>
    <Route element={<Protected/>}><Route element={<Layout/>}>
      <Route index element={<Dashboard/>}/>
      <Route path="stations" element={<Stations/>}/><Route path="stations/:id" element={<StationDetail/>}/>
      <Route path="reservations" element={<Reservations/>}/><Route path="reservations/new" element={<NewReservation key={location.search}/>}/><Route path="reservations/:id" element={<ReservationDetail/>}/>
      <Route path="charging" element={<ChargingHistory/>}/><Route path="charging/new" element={<StartCharging/>}/><Route path="charging/:id" element={<ChargingDetail/>}/>
      <Route path="bills" element={<Bills/>}/><Route path="bills/session/:sessionId" element={<PendingBill/>}/><Route path="bills/:id" element={<BillDetail/>}/>
    </Route></Route>
    <Route path="*" element={<main><Empty title="Page not found"><Action to="/">Go to overview</Action></Empty></main>}/>
  </Routes></ErrorBoundary></ToastProvider></AuthProvider>;
}
