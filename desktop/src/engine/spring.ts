/** A spring that things in the interface hang on: it keeps its speed when the target changes mid-way. */
export class Spring {
  v = 0;
  target: number;
  constructor(public x: number, public stiffness = 170, public damping = 22) {
    this.target = x;
  }
  /** Moves on by dt ms. Returns false once it has come to rest. */
  step(dt: number): boolean {
    let left = Math.min(64, dt) / 1000;
    while (left > 0) {
      const h = Math.min(left, 1 / 240);
      this.v += ((this.target - this.x) * this.stiffness - this.v * this.damping) * h;
      this.x += this.v * h;
      left -= h;
    }
    if (Math.abs(this.target - this.x) < 0.0006 && Math.abs(this.v) < 0.004) {
      this.x = this.target;
      this.v = 0;
      return false;
    }
    return true;
  }
}

export const calm = () => matchMedia('(prefers-reduced-motion: reduce)').matches;
