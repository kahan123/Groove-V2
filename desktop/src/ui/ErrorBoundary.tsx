import React from 'react';
import { reportCrash } from '../engine/crash';
import { forgetPages } from '../engine/keep';

interface State {
  broke: string | null;
}
const HERE = navigator.userAgent.includes('Android') ? 'phone' : 'PC';

/** Last line of defence: the whole app stopped. The library is on disk, so nothing is lost. */
export class ErrorBoundary extends React.Component<{ children: React.ReactNode }, State> {
  state: State = { broke: null };
  static getDerivedStateFromError = (error: unknown): State => ({ broke: error instanceof Error ? error.message : String(error || 'Unexpected error') });
  componentDidCatch(error: unknown, info: React.ErrorInfo): void {
    reportCrash('app', error, info?.componentStack || '');
    forgetPages();
  }
  render() {
    if (this.state.broke === null) return this.props.children;
    return (
      <div className="grid h-full place-items-center p-6">
        <div className="satin w-full max-w-md rounded-[28px] p-7 text-center">
          <h1 className="hk m-0 text-[26px]">Groove hit a snag</h1>
          <p className="mt-2 text-[15px] ink2">Your library is saved on this {HERE}. The problem has been reported.</p>
          <button type="button" onClick={() => window.location.reload()} className="bronze press mt-4 h-12 w-full rounded-full text-[15px] font-bold">
            Reload Groove
          </button>
          <p className="m-0 mt-4 text-[12.5px] ink3">{this.state.broke}</p>
        </div>
      </div>
    );
  }
}

/** Around each page, so one that breaks leaves the music and the rest of Groove alone. */
export class PageGuard extends React.Component<{ children: React.ReactNode; name: string; /** What to do instead of showing a note, such as closing a panel. */ onBreak?: () => void; onHome?: () => void }, State> {
  state: State = { broke: null };
  static getDerivedStateFromError = ErrorBoundary.getDerivedStateFromError;
  componentDidCatch(error: unknown, info: React.ErrorInfo): void {
    reportCrash(this.props.name, error, info?.componentStack || '');
    forgetPages();
    if (this.props.onBreak) {
      this.props.onBreak();
      this.setState({ broke: null });
    }
  }
  render() {
    if (this.state.broke === null) return this.props.children;
    if (this.props.onBreak) return null;
    return (
      <div role="alert" className="satin mx-auto my-8 flex max-w-[560px] flex-col items-center rounded-[28px] px-7 py-11 text-center">
        <h1 className="hk m-0 text-[26px]">This page hit a snag</h1>
        <p className="m-0 mt-2 max-w-[40ch] text-[15.5px] ink2">Everything else keeps working, and the problem has been reported.</p>
        <div className="mt-6 flex flex-wrap justify-center gap-3">
          <button type="button" onClick={() => this.setState({ broke: null })} className="bronze press h-12 rounded-full px-6 text-[15px] font-bold">
            Try again
          </button>
          {this.props.onHome && (
            <button type="button" onClick={this.props.onHome} className="cream press h-12 rounded-full px-6 text-[15px] font-bold">
              Go to Home
            </button>
          )}
        </div>
        <p className="m-0 mt-5 text-[12.5px] ink3">{this.state.broke}</p>
      </div>
    );
  }
}
