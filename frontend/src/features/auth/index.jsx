import { useState } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../../app/auth';
import { Brand } from '../../components/Layout';
import { Button, ErrorNotice, Field } from '../../components/ui';
export function AuthPage({ register = false }) {
  const { user, api, signIn } = useAuth();
  const navigate = useNavigate(), location = useLocation();
  const [error, setError] = useState(null), [busy, setBusy] = useState(false);
  if (user) return <Navigate replace to={location.state?.from || '/'} />;
  async function submit(event) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    const email = fields.get('email').trim(), password = fields.get('password');
    if (Array.from(password).length < 8) {
      return setError(new Error('Enter a password with at least 8 characters.'));
    }
    if (new TextEncoder().encode(password).length > 72) {
      return setError(new Error('Your password is too long. Try using fewer characters.'));
    }
    if (register && password !== fields.get('confirm')) return setError(new Error('Passwords do not match.'));
    setBusy(true); setError(null);
    try {
      if (register) {
        await api('/api/auth/register', { method: 'POST', body: { email, password } });
        navigate('/login', { replace: true, state: { registered: true } });
      } else await signIn({ email, password });
    } catch (failure) { setError(failure); }
    finally { setBusy(false); }
  }
  return <div className="auth-shell"><div className="auth-graphic"><Brand/><div><div className="station-graphic" aria-hidden="true"><span>ϟ</span></div><h2>Power for<br/>the road ahead.</h2><p>Plan, charge and track every journey.</p></div></div>
    <main className="auth-main"><div className="auth-form">
      <h1>{register ? 'Create your account' : 'Welcome back'}</h1>
      <p>{register ? 'Set up your Voltline account.' : 'Sign in to manage your charging.'}</p>
      {location.state?.registered && <div className="notice" role="status">Account created. You can now sign in.</div>}
      <form onSubmit={submit}><Field label="Email address" name="email" type="email" autoComplete="email" required maxLength={254}/>
        <Field label="Password" name="password" type="password" required autoComplete={register ? 'new-password' : 'current-password'}/>
        {register && <Field label="Confirm password" name="confirm" type="password" required autoComplete="new-password"/>}
        <ErrorNotice error={error}/><Button busy={busy} disabled={busy}>{busy ? 'Please wait…' : register ? 'Create account' : 'Sign in'}</Button>
      </form><p>{register ? 'Already have an account? ' : 'New to Voltline? '}<Link to={register ? '/login' : '/register'}>{register ? 'Sign in' : 'Create an account'}</Link></p>
    </div></main></div>;
}
