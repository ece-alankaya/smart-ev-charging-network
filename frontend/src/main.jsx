import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import { isMock } from './services/client';
import App from './App';
import './styles/main.css';

const root = createRoot(document.getElementById('root'));
async function start() {
  if (isMock) {
    const { worker } = await import('./mocks/browser');
    await worker.start({
      onUnhandledRequest(request, print) {
        if (new URL(request.url).pathname.startsWith('/api/')) print.error();
      }
    });
  }
  root.render(<BrowserRouter><App /></BrowserRouter>);
}
start().catch(() => root.render(<main><h1>Could not start Voltline</h1><p>Check the local mock worker configuration and reload.</p></main>));
