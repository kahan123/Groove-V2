/*
 * YouTube puts some anonymous sessions in a group whose links are all cut off after 1 MB (measured
 * 2026-12-22: about 3 in 10). The group sticks to the session, so an unlucky launch couldn't play
 * anything until Groove was restarted. Streams therefore get a session of their own that is checked
 * before it's trusted, and replaced when one of its links is cut.
 */
export class StreamSession<T> {
  private current: Promise<{ client: T; no: number }> | null = null;
  private no = 0;
  private openedAt = 0;
  private retired = 0;

  constructor(
    private readonly create: () => Promise<T>,
    /** false only when the session is definitely cut off; "can't tell" counts as fine. */
    private readonly check: (client: T) => Promise<boolean>,
    private readonly tries = 6,
    /** A session this young was just checked: one dead link isn't its fault. */
    private readonly graceMs = 15_000
  ) {}

  get(): Promise<{ client: T; no: number }> {
    if (!this.current) {
      const job = this.open();
      this.current = job;
      job.catch(() => {
        if (this.current === job) this.current = null;
      });
    }
    return this.current;
  }

  /** A link made by session `no` was cut. Starts another, unless someone already did. */
  async retire(no: number): Promise<void> {
    if (no === this.no && no > this.retired && Date.now() - this.openedAt >= this.graceMs) {
      this.retired = no;
      this.current = null;
    }
    // Others complaining about the same session just wait for its replacement.
    await this.get();
  }

  private async open(): Promise<{ client: T; no: number }> {
    let client: T | null = null;
    for (let i = 0; i < this.tries; i++) {
      client = await this.create();
      if (await this.check(client).catch(() => true)) break;
    }
    this.openedAt = Date.now();
    return { client: client!, no: ++this.no };
  }
}
