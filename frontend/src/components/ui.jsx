import { createContext, useContext, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
export const Card = ({ children, className = '' }) => <section className={'card ' + className}>{children}</section>;
export const Button = ({ className = '', busy = false, children, ...props }) =>
  <button className={'button ' + className} aria-busy={busy || undefined} {...props}>
    {busy && <span className="spinner" aria-hidden="true" />}{children}
  </button>;
export const Action = ({ to, children, secondary = false }) => <Link className={'button ' + (secondary ? 'secondary' : '')} to={to}>{children}</Link>;
export function Heading({ title, description, action }) {
  return <header className="page-heading"><div><h1>{title}</h1>{description && <p>{description}</p>}</div>{action}</header>;
}
export const Badge = ({ value }) => <span className={'badge ' + value?.toLowerCase()}>{value?.replaceAll('_', ' ')}</span>;
export const Loading = () => <div className="skeleton" role="status" aria-label="Loading"><i/><i/><i/></div>;
export const Empty = ({ title = 'Nothing here yet', children }) => <Card className="empty"><h3>{title}</h3>{children}</Card>;
export function ErrorNotice({ error, retry }) {
  return error && <div className="notice error" role="alert"><div>{error.message}
    {error.requestId && <small>Request ID {error.requestId}</small>}</div>
    {retry && <Button type="button" className="secondary" onClick={retry}>Try again</Button>}</div>;
}
export const Field = ({ label, children, ...props }) => <label className="field">{label}{children ?? <input {...props} />}</label>;
export function DataView({ resource, children }) {
  if (resource.loading) return <Loading />;
  if (resource.error) return <ErrorNotice error={resource.error} retry={resource.reload} />;
  return resource.data != null ? children(resource.data) : null;
}
export function Table({ columns, rows }) {
  return <div className="table-scroll"><table><thead><tr>{columns.map(c => <th scope="col" key={c}>{c}</th>)}</tr></thead>
    <tbody>{rows.map(({ id, cells }) => <tr key={id}>{cells.map((cell, i) => <td key={i}>{cell}</td>)}</tr>)}</tbody></table></div>;
}
export function Confirm({ title, text, busy, onClose, onConfirm }) {
  const dialog = useRef(null);
  useEffect(() => { dialog.current.showModal(); }, []);
  return <dialog ref={dialog} aria-labelledby="confirm-title" onCancel={event => { event.preventDefault(); if (!busy) onClose(); }}>
    <h2 id="confirm-title">{title}</h2><p>{text}</p><div className="actions">
      <Button type="button" className="secondary" disabled={busy} onClick={onClose} autoFocus>Go back</Button>
      <Button type="button" busy={busy} disabled={busy} onClick={onConfirm}>{busy ? 'Working…' : 'Confirm'}</Button>
    </div>
  </dialog>;
}
const Toast = createContext(() => {});
export const useToast = () => useContext(Toast);
export function ToastProvider({ children }) {
  const [toast, setToast] = useState('');
  useEffect(() => { if (!toast) return; const id = setTimeout(() => setToast(''), 4400); return () => clearTimeout(id); }, [toast]);
  return <Toast.Provider value={setToast}>{children}<div className="toast-region" aria-live="polite">{toast && <div className="toast">{toast}</div>}</div></Toast.Provider>;
}
