/// <reference types="vite/client" />
import type { GrooveDesktopBridge } from '../electron/preload';

declare global {
  interface Window {
    grooveDesktop: GrooveDesktopBridge;
  }
}
