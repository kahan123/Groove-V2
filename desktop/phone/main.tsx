import './native';
import React from 'react';
import ReactDOM from 'react-dom/client';
import App from '../src/App';
import { usePhoneEngine } from '../src/engine/usePhoneEngine';
import { ErrorBoundary } from '../src/ui/ErrorBoundary';
import '../src/index.css';
import '../src/water/water.css';

ReactDOM.createRoot(document.getElementById('root')!).render(
  <ErrorBoundary>
    <App use={usePhoneEngine} />
  </ErrorBoundary>
);
