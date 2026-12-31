// Draws karaoke lyrics (.cdg files) on a canvas, for Stream to Device. Loaded before app.js.
// A .cdg file is a stream of 24-byte packets, 300 per second, each changing part of a picture of
// 300 x 216 points in 16 colors. The outermost 6 columns and 12 rows are a border.
class CdgLyrics {
  static WIDTH = 300;
  static HEIGHT = 216;
  static BORDER_X = 6;
  static BORDER_Y = 12;
  static VISIBLE_WIDTH = CdgLyrics.WIDTH - 2 * CdgLyrics.BORDER_X;
  static VISIBLE_HEIGHT = CdgLyrics.HEIGHT - 2 * CdgLyrics.BORDER_Y;
  static PACKET_SIZE = 24;
  static PACKETS_PER_SECOND = 300;

  /** @param {ArrayBuffer} data the .cdg file */
  constructor(data) {
    this.data = new Uint8Array(data);
    this.packetCount = Math.floor(this.data.length / CdgLyrics.PACKET_SIZE);
    this.points = new Uint8Array(CdgLyrics.WIDTH * CdgLyrics.HEIGHT);
    this.reset();
  }

  reset() {
    this.next = 0;
    this.points.fill(0);
    this.colors = new Array(16).fill(0).map(() => [0, 0, 0]);
    this.shiftX = 0;
    this.shiftY = 0;
    this.changed = true;
  }

  /** Brings the picture to this time in the song. */
  seek(seconds) {
    const target = Math.min(this.packetCount,
      Math.max(0, Math.floor(seconds * CdgLyrics.PACKETS_PER_SECOND)));
    // Every packet builds on those before it, so going back starts again from the beginning.
    if (target < this.next) this.reset();
    while (this.next < target) this.apply(this.next++ * CdgLyrics.PACKET_SIZE);
  }

  apply(at) {
    if ((this.data[at] & 0x3f) !== 9) return; // not a graphics packet
    const d = at + 4;
    switch (this.data[at + 1] & 0x3f) {
      case 1:  this.points.fill(this.data[d] & 0x0f); break;
      case 2:  this.fillBorder(this.data[d] & 0x0f); break;
      case 6:  this.drawTile(d, false); break;
      case 38: this.drawTile(d, true); break;
      case 20: this.scroll(d, false); break;
      case 24: this.scroll(d, true); break;
      case 30: this.loadColors(d, 0); break;
      case 31: this.loadColors(d, 8); break;
      default: return;
    }
    this.changed = true;
  }

  fillBorder(color) {
    const { WIDTH, HEIGHT, BORDER_X, BORDER_Y } = CdgLyrics;
    for (let y = 0; y < HEIGHT; y++) {
      for (let x = 0; x < WIDTH; x++) {
        if (y < BORDER_Y || y >= HEIGHT - BORDER_Y || x < BORDER_X || x >= WIDTH - BORDER_X) {
          this.points[y * WIDTH + x] = color;
        }
      }
    }
  }

  /** A tile of 6 x 12 points in two colors; xor combines it with what is there. */
  drawTile(d, xor) {
    const { WIDTH, HEIGHT } = CdgLyrics;
    const colors = [this.data[d] & 0x0f, this.data[d + 1] & 0x0f];
    const top = (this.data[d + 2] & 0x1f) * 12;
    const left = (this.data[d + 3] & 0x3f) * 6;
    if (top + 12 > HEIGHT || left + 6 > WIDTH) return;
    for (let row = 0; row < 12; row++) {
      const bits = this.data[d + 4 + row];
      for (let column = 0; column < 6; column++) {
        const color = colors[(bits >> (5 - column)) & 1];
        const point = (top + row) * WIDTH + left + column;
        this.points[point] = xor ? this.points[point] ^ color : color;
      }
    }
  }

  scroll(d, wrap) {
    const { WIDTH, HEIGHT } = CdgLyrics;
    const color = this.data[d] & 0x0f;
    const horizontal = this.data[d + 1] & 0x3f;
    const vertical = this.data[d + 2] & 0x3f;
    const step = (command, size) => (command === 1 ? size : command === 2 ? -size : 0);
    const dx = step(horizontal >> 4, 6);
    const dy = step(vertical >> 4, 12);
    this.shiftX = Math.min(5, horizontal & 0x07);
    this.shiftY = Math.min(11, vertical & 0x0f);
    if (!dx && !dy) return;
    const old = this.points.slice();
    for (let y = 0; y < HEIGHT; y++) {
      for (let x = 0; x < WIDTH; x++) {
        const fromX = x - dx;
        const fromY = y - dy;
        const inside = fromX >= 0 && fromX < WIDTH && fromY >= 0 && fromY < HEIGHT;
        this.points[y * WIDTH + x] = inside || wrap
          ? old[((fromY + HEIGHT) % HEIGHT) * WIDTH + ((fromX + WIDTH) % WIDTH)]
          : color;
      }
    }
  }

  /** Eight colors of 4 bits each for red, green and blue, in two bytes. */
  loadColors(d, first) {
    for (let i = 0; i < 8; i++) {
      const high = this.data[d + i * 2] & 0x3f;
      const low = this.data[d + i * 2 + 1] & 0x3f;
      this.colors[first + i] = [
        (high >> 2) * 17,
        (((high & 0x03) << 2) | (low >> 4)) * 17,
        (low & 0x0f) * 17,
      ];
    }
  }

  /** Writes the visible part (VISIBLE_WIDTH x VISIBLE_HEIGHT) as red, green, blue, alpha. */
  paint(rgba) {
    const { WIDTH, BORDER_X, BORDER_Y, VISIBLE_WIDTH, VISIBLE_HEIGHT } = CdgLyrics;
    let out = 0;
    for (let y = 0; y < VISIBLE_HEIGHT; y++) {
      const row = (y + BORDER_Y + this.shiftY) * WIDTH;
      for (let x = 0; x < VISIBLE_WIDTH; x++) {
        const color = this.colors[this.points[row + x + BORDER_X + this.shiftX]];
        rgba[out++] = color[0];
        rgba[out++] = color[1];
        rgba[out++] = color[2];
        rgba[out++] = 255;
      }
    }
    this.changed = false;
  }
}

if (typeof module !== 'undefined') module.exports = CdgLyrics;
