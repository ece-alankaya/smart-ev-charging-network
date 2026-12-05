import { createContext, useContext, useMemo, useRef, useState } from 'react';
import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { createClient } from '../services/client';
const Auth = createContext(null);
export const useAuth = () => useContext(Auth);
export function AuthProvider({ children }) {
  const token = useRef(null);
  const [user, setUser] = useState(null);
  const api = useMemo(() => createClient({ token: () => token.current, unauthenticated: signOut }), []);
  function signOut() { token.current = null; setUser(null); }
  async function signIn(body) {
    const { data } = await api('/api/auth/login', { method: 'POST', body });
    token.current = data.accessToken;
    try { setUser((await api('/api/auth/me')).data); }
    catch (error) { signOut(); throw error; }
  }
  return <Auth.Provider value={{ api, user, signIn, signOut }}>{children}</Auth.Provider>;
}
export function Protected() {
  const { user } = useAuth();
  const location = useLocation();
  return user ? <Outlet /> : <Navigate to="/login" state={{ from: location.pathname + location.search }} replace />;
}
