(() => {
  const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
  const rand = (n) => crypto.getRandomValues(new Uint32Array(1))[0] % n;

  // Шапка становится плотной, когда страницу прокрутили.
  const header = document.getElementById("header");
  const onScroll = () => header.classList.toggle("scrolled", scrollY > 8);
  addEventListener("scroll", onScroll, { passive: true });
  onScroll();

  // Блоки проявляются при прокрутке.
  const reveal = new IntersectionObserver((entries) => entries.forEach((e) => {
    if (e.isIntersecting) { e.target.classList.add("shown"); reveal.unobserve(e.target); }
  }), { rootMargin: "0px 0px -10% 0px" });
  document.querySelectorAll(".reveal").forEach((el) => reveal.observe(el));
  document.documentElement.classList.add("js");

  // Шифро-фон первого экрана: поле символов вдоль диагонали среза, медленно мутирует.
  const canvas = document.getElementById("cipher");
  const ctx = canvas.getContext("2d");
  const GLYPHS = "ABCDEF0123456789/\\|:;.#=+";
  const CELL = 14;
  let cols = 0, rows = 0, grid = [];
  function resize() {
    const r = canvas.getBoundingClientRect(), dpr = devicePixelRatio || 1;
    canvas.width = r.width * dpr; canvas.height = r.height * dpr;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    cols = Math.ceil(r.width / CELL); rows = Math.ceil(r.height / CELL);
    grid = Array.from({ length: cols * rows }, (_, i) => {
      const x = (i % cols) / cols, y = Math.floor(i / cols) / rows;
      const d = Math.abs(y - (1.1 - x * 0.9));
      const p = Math.max(0, 0.55 - d) * (0.4 + x);
      return Math.random() < p ? GLYPHS[rand(GLYPHS.length)] : "";
    });
    draw();
  }
  function draw() {
    const r = canvas.getBoundingClientRect();
    ctx.clearRect(0, 0, r.width, r.height);
    ctx.font = "11px 'JetBrains Mono', monospace";
    for (let i = 0; i < grid.length; i++) {
      if (!grid[i]) continue;
      const x = i % cols;
      ctx.fillStyle = x / cols > 0.62 ? "#5a5a61" : "#2c2c30";
      ctx.fillText(grid[i], x * CELL, Math.floor(i / cols) * CELL + 11);
    }
  }
  resize();
  addEventListener("resize", resize);
  // Мутирует, только пока первый экран виден: внизу страницы батарею не тратим.
  let visible = true;
  new IntersectionObserver(([e]) => { visible = e.isIntersecting; }).observe(canvas);
  if (!calm) setInterval(() => {
    if (!visible || document.hidden) return;
    for (let k = 0; k < 40; k++) {
      const i = rand(grid.length);
      if (grid[i]) grid[i] = GLYPHS[rand(GLYPHS.length)];
    }
    draw();
  }, 120);

  // ASCII-плита внизу страницы: знак по тем же точкам, что ic_monolith_mark.xml,
  // вокруг — рассеянный ореол из символов.
  const art = document.getElementById("ascii");
  const POLYS = [[[34, 20], [66, 20], [66, 46], [34, 58]], [[38, 63], [70, 51], [70, 88], [38, 88]]];
  const RECTS = [[72, 44, 5], [79, 40, 4], [76, 50, 3], [85, 45, 3], [90, 39, 2], [29, 60, 4], [24, 63, 3]];
  const inside = (x, y) =>
    POLYS.some((poly) => poly.every(([ax, ay], i) => {
      const [bx, by] = poly[(i + 1) % poly.length];
      return (bx - ax) * (y - ay) - (by - ay) * (x - ax) >= 0;
    })) || RECTS.some(([rx, ry, d]) => x >= rx && x < rx + d && y >= ry && y < ry + d);
  const W = 120, H = 52, X0 = -4, X1 = 116, Y0 = 8, Y1 = 100;
  const DENSE = "#%@&$", SPARSE = ".:-=+*";
  let s = "";
  for (let r = 0; r < H; r++) {
    for (let c = 0; c < W; c++) {
      const x = X0 + (c + 0.5) * (X1 - X0) / W, y = Y0 + (r + 0.5) * (Y1 - Y0) / H;
      if (inside(x, y)) { s += DENSE[rand(DENSE.length)]; continue; }
      const glow = Math.max(0, 1 - Math.hypot((x - 54) / 52, (y - 54) / 40));
      s += Math.random() < glow * glow * 0.7 ? SPARSE[rand(SPARSE.length)] : " ";
    }
    s += "\n";
  }
  art.textContent = s;
})();
