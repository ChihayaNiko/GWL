// Deterministic, locally drawn landscapes. No artwork is included in a story.
export function paint(el, id) {
  let n = id % 7,
    seed = id + 40,
    r = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
  let w = (el.width = el.clientWidth * 2),
    h = (el.height = el.clientHeight * 2),
    c = el.getContext("2d");
  let [top, mid, low, land, ink] = [
    ["#0e1641", "#394d9c", "#ffaf99", "#353873", "#10152f"],
    ["#479bd1", "#9cd9ec", "#fff3cc", "#4a92a5", "#1e485e"],
    ["#5766b5", "#e59dc4", "#ffe4ae", "#765881", "#382d58"],
    ["#103948", "#347775", "#c8df98", "#1f5b54", "#0c3439"],
    ["#b45173", "#ff9367", "#ffe09b", "#985068", "#402b51"],
    ["#485a92", "#97b8da", "#f6f1ff", "#758ba9", "#293655"],
    ["#9780cb", "#ffc4d9", "#fff4cd", "#a46f9b", "#4f3868"],
  ][n];
  function grad(y, z, ...colors) {
    let g = c.createLinearGradient(0, y, 0, z);
    colors.forEach((x, i) => g.addColorStop(i / (colors.length - 1), x));
    return g;
  }
  function box(x, y, a, b, f) {
    c.fillStyle = f;
    c.fillRect(x, y, a, b);
  }
  function dot(x, y, a, f, b = a) {
    c.fillStyle = f;
    c.beginPath();
    c.ellipse(x, y, a, b, 0, 0, 7);
    c.fill();
  }
  function poly(f, ...p) {
    c.fillStyle = f;
    c.beginPath();
    for (let i = 0; i < p.length; i += 2) c.lineTo(p[i], p[i + 1]);
    c.fill();
  }
  function glow(x, y, a, f) {
    let g = c.createRadialGradient(x, y, 0, x, y, a);
    g.addColorStop(0, f);
    g.addColorStop(1, f.slice(0, 7) + "00");
    dot(x, y, a, g);
  }
  let X = w * (w / h < 2.6 ? 0.66 : 0.76),
    Y = h * 0.72;
  box(0, 0, w, h, grad(0, Y, top, mid, low));
  for (let i = 0; i < w * 1.7; i++) {
    let x = r() * w,
      y = r() * Y,
      s = r() ** 8 * 2 + 0.4;
    if (!n)
      glow(
        x,
        h * (0.68 - (x / w) * 0.8 + (r() + r() + r() - 1.5) * 0.24),
        r() * 40,
        "#afaaff12",
      );
    if (!n || n == 5 || n == 3) {
      dot(x, y, s, "#ffffff90");
      if (s > 2.35) {
        dot(x, y, s * 4, "#ffffff72", 0.65);
        dot(x, y, 0.65, "#ffffff80", s * 5);
      }
    }
  }
  if (!n)
    for (let i = 0; i < 6; i++) {
      let x = w * r(),
        y = h * r() * 0.5;
      poly("#e2efffb0", x, y, x + h * 0.23, y - h * 0.15, x + 4, y);
      glow(x, y, 9, "#ffffffaa");
    }
  if (n != 3) {
    let x = w * 0.43,
      y = h * 0.41;
    glow(x, y, h * 0.29, "#fff1b886");
    dot(x, y, h * 0.095, "#fff5d9");
    if (!n) dot(x + h * 0.03, y - h * 0.022, h * 0.093, "#404d93");
  }
  for (let i = 0; i < 26; i++) {
    let x = r() * w,
      y = h * (0.23 + r() * 0.46),
      a = h * (0.02 + r() * 0.08);
    for (let j = 0; j < 35; j++)
      dot(
        x + (r() - 0.5) * a * 6,
        y - r() * a * 0.55,
        r() * a * 1.7,
        n ? "#fff7ee21" : "#ffbdd919",
        r() * a * 0.35,
      );
  }
  for (let j = 0; j < 3; j++) {
    let y = 0;
    for (let x = 0; x < w; x++) {
      y = y * 0.98 + r() * 4 - 2;
      let t =
        Y -
        h * (0.14 - j * 0.045) +
        Math.sin((x / h) * 8 + j) * h * 0.055 +
        Math.cos((x / h) * 20) * h * 0.018 +
        y;
      box(x, t, 1, Y - t + 1, land + ["77", "aa", "ff"][j]);
    }
  }
  box(0, Y, w, h - Y, grad(Y, h, mid, ink));
  for (let i = 0; i < 1500; i++) {
    let x = w * r(),
      y = r();
    box(
      x,
      Y + y * h * 0.28,
      r() * h * 0.06,
      1 + r() * 2,
      Math.abs(x - X) < r() * h * 0.19 ? "#ffe2aa99" : "#f2edff35",
    );
  }
  if (n == 0 || n == 1) {
    for (let x = w; x > 0; x--) {
      let t =
        h *
        (0.94 -
          0.23 * Math.exp(-(((x - X) / h / 0.38) ** 2)) +
          0.045 * Math.sin((x / h) * 14) +
          0.009 * Math.cos(x / 9) +
          r() * 0.012);
      box(x, t, 1, h, ink);
    }
    c.save();
    c.translate(X, h * 0.74);
    c.scale(h / 500, h / 500);
    poly("#fff7cf48", 0, -205, -470, -245, -490, -150);
    poly("#fff7cf45", 0, -205, 440, -250, 430, -153);
    poly("#ede2d6", -21, 0, -11, -180, 11, -180, 21, 0);
    poly("#566186", -7, 0, -3, -180, 11, -180, 21, 0);
    for (let j = 0; j < 3; j++) box(-6, -40 - j * 47, 5, 12, "#ffda85");
    box(-19, -189, 38, 9, ink);
    box(-13, -215, 26, 26, "#ffeaac");
    poly(ink, -21, -215, 0, -232, 21, -215);
    box(-1, -245, 2, 23, ink);
    glow(0, -202, 74, "#ffbd55bb");
    glow(0, -202, 24, "#fffce4ff");
    for (let j = 0; j < 4; j++) {
      let x = 22 + j * 31,
        y = -23 + j * 3;
      box(x, y, 33, 40, ink);
      poly(ink, x - 6, y, x + 14, y - 17, x + 36, y);
      box(x + 7, y + 6, 6, 8, "#ffd379");
    }
    c.restore();
  } else if (n == 4 || n == 2) {
    box(0, Y, w, h, ink);
    for (let j = 0; j < 12; j++) {
      let x = w * r(),
        y = Y - h * r() * 0.21;
      box(x, y, 65, h, ink);
      for (let k = 0; k < 4; k++) box(x + 9 + k * 12, y + 9, 6, 9, low);
    }
    for (let i = 0; i < 3; i++) {
      let x = w * (i * 0.43 + 0.08);
      box(x, h * 0.18, 6, h, ink);
      box(x - 22, h * 0.23, 50, 5, ink);
      for (let j = 0; j < 3; j++) {
        c.strokeStyle = ink;
        c.lineWidth = 2;
        c.beginPath();
        c.moveTo(x, h * 0.23 + j * 10);
        c.quadraticCurveTo(
          x + w * 0.22,
          h * 0.5,
          x + w * 0.43,
          h * 0.23 + j * 10,
        );
        c.stroke();
      }
    }
    if (n == 2) {
      box(X - 98, Y - 105, 196, 104, ink);
      box(X - 91, Y - 98, 182, 90, "#fff0cb");
      glow(X, Y - 60, 147, "#ffcd9b66");
    }
  } else {
    for (let i = 0; i < 110; i++) {
      let x = r() * w,
        a = h * (0.1 + r() * 0.85) * (0.18 + Math.abs(x / w - 0.52) * 1.8);
      for (let j = 0; j < 8; j++)
        poly(
          ink,
          x,
          h - a + j * a * 0.1,
          x - a * (0.06 + j * 0.018),
          h - a + j * a * 0.1 + a * 0.35,
          x + a * (0.06 + j * 0.018),
          h - a + j * a * 0.1 + a * 0.35,
        );
    }
    for (let i = 0; i < 145; i++) {
      let x = r() * w,
        y = h * r(),
        s = r() * 5;
      dot(x, y, s, n == 6 ? "#ffc6db" : "#fffec1");
      glow(x, y, s * 6, n == 3 ? "#edff5488" : "#ffffff44");
    }
  }
  for (let i = 0; i < w * h * 0.08; i++)
    box(r() * w, r() * h, 1, 1, "#ffffff18");
}
