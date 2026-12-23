import './stub';
import React from 'react';
import ReactDOM from 'react-dom/client';
import App from '../src/App';
import '../src/index.css';
import '../src/water/water.css';

try {
  localStorage.setItem('groove.whatsNewSeen', '6.1.0');
} catch {
  /* Storage can be off inside a preview. */
}
ReactDOM.createRoot(document.getElementById('root')!).render(<App />);
