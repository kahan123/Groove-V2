import React from 'react';

interface State {
  hasError: boolean;
  message: string;
}

/** Last line of defence: report the crash and offer a reload. The library is on disk, so nothing is lost. */
export class ErrorBoundary extends React.Component<{ children: React.ReactNode }, State> {
  state: State = { hasError: false, message: '' };

  static getDerivedStateFromError(error: unknown): State {
    return { hasError: true, message: error instanceof Error ? error.message : String(error || 'Unexpected error') };
  }

  componentDidCatch(error: unknown, info: React.ErrorInfo): void {
    const stack = error instanceof Error ? error.stack || error.message : String(error);
    try {
      void window.grooveDesktop?.window?.reportError?.('react-error-boundary', `${stack}\n${info?.componentStack || ''}`);
    } catch {
      // best-effort crash reporting
    }
  }

  render() {
    if (!this.state.hasError) return this.props.children;
    return (
      <div className="grid h-full place-items-center p-6">
        <div className="satin w-full max-w-md rounded-[28px] p-7 text-center">
          <div className="mono" style={{ color: 'var(--alert)' }}>
            Something broke
          </div>
          <h1 className="hk m-0 mt-2 text-[26px]">Groove hit a snag</h1>
          <p className="mt-2 text-[13.5px] ink2">{this.state.message || 'An unexpected problem occurred.'} Your library is saved on this PC.</p>
          <button type="button" onClick={() => window.location.reload()} className="bronze press mt-4 h-12 w-full rounded-full text-[15px] font-bold">
            Reload Groove
          </button>
        </div>
      </div>
    );
  }
}
