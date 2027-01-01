struct Params {
    size: vec4f,
    tint: vec4f,
    base: vec4f,
    motion: vec4f,
    levels: array<vec4f, 16>,
}
@group(0) @binding(0) var<uniform> p: Params;

struct Vertex {
    @builtin(position) pos: vec4f,
    @location(0) uv: vec2f,
}

@vertex
fn vertex(@builtin(vertex_index) i: u32) -> Vertex {
    let uv = vec2f(f32((i << 1u) & 2u), f32(i & 2u));
    return Vertex(vec4f(uv * vec2f(2.0, -2.0) + vec2f(-1.0, 1.0), 0.0, 1.0), uv);
}

// Скругление всей панели, независимо от количества полос у края.
fn mask(uv: vec2f) -> f32 {
    if p.size.z == 0.0 { return 1.0; }
    let r = min(p.size.z, min(p.size.x, p.size.y) * 0.5);
    let q = abs(uv - 0.5) * p.size.xy - p.size.xy * 0.5 + r;
    return clamp(r + 0.5 - length(max(q, vec2f(0.0))), 0.0, 1.0);
}

fn output_color(rgb: vec3f, alpha: f32) -> vec4f {
    let linear = select(rgb / 12.92, pow((rgb + 0.055) / 1.055, vec3f(2.4)), rgb > vec3f(0.04045));
    return vec4f(select(rgb, linear, p.motion.z > 0.5), alpha);
}

// Спектр расходится от кнопки воспроизведения (`motion.w` — её место, доля
// ширины): басы у неё, верха к краям. Столбики тонкие и кверху тают, чтобы
// подписи поверх них читались.
@fragment
fn bars(v: Vertex) -> @location(0) vec4f {
    let center = p.motion.w * p.size.x;
    let pitch = max(center, p.size.x - center) / 64.0;
    let cell = min(abs(v.uv.x * p.size.x - center) / pitch, 63.9999);
    let index = u32(cell);
    let level = p.levels[index / 4u][index % 4u];
    let top = p.size.y * 0.54;
    let h = top * level;
    let side = min(2.0 * p.size.w, pitch * 0.25);
    let y = p.size.y * (1.0 - v.uv.y);
    let r = min(side, h);
    let d = vec2f(abs(fract(cell) - 0.5) * pitch - side, y - h) + r;
    let dist = length(max(d, vec2f(0.0))) + min(max(d.x, d.y), 0.0) - r;
    let coverage = clamp(0.5 - dist, 0.0, 1.0) * min(h, 1.0);
    let fade = mix(1.0, 0.12, clamp(y / top, 0.0, 1.0));
    return output_color(p.tint.rgb, p.tint.a * fade * mask(v.uv) * coverage);
}

// Мягкий гребень и широкая полупрозрачная сторона волны.
fn ribbon(d: f32, width: f32) -> f32 {
    let s = d / width;
    return exp2(-abs(s) * 11.0) * 0.22 + exp2(-s * s * select(5.0, 0.8, s > 0.0)) * 0.78;
}

@fragment
fn wave(v: Vertex) -> @location(0) vec4f {
    let t = p.motion.x;
    let pulse = p.motion.y;
    let x = v.uv.x;
    let y = v.uv.y;
    // Несовпадающие периоды дают непрерывное течение без смены кадров по кругу.
    let drift = sin(4.1 * x - t * 0.54 + 0.65 * sin(3.0 * y + t * 0.39));
    let swell = sin(6.4 * x + t * 0.73 + 0.7 * sin(4.0 * x - t * 0.45));
    let crest = 0.37 + 0.16 * drift + 0.055 * swell;
    let a = ribbon(crest - y, 0.23 + pulse * 0.05);
    let b = ribbon(y - (0.32 - 0.17 * swell + 0.068 * sin(8.0 * x - t)), 0.20);
    let c = ribbon(0.46 + 0.11 * sin(5.0 * x - 0.85 * t) - y, 0.31);
    let field = 0.5 + 0.5 * sin(5.4 * x + 3.8 * y - t * 0.68 + drift);
    let light = p.base.g > 0.5;
    let strength = 0.24 + 0.22 * field + 0.46 * a + 0.32 * b + 0.12 * c + pulse * 0.08;
    // За названием и кнопками цвет постепенно переходит в фон темы.
    let compact = 1.0 - smoothstep(360.0, 590.0, p.size.y / p.size.w);
    let fade = 1.0 - smoothstep(0.48 - 0.18 * compact, 0.89 - 0.26 * compact, y);
    let weight = min(strength, 1.0) * fade * select(1.0, 0.68, light);
    // На краях потоков слегка сдвигаем оттенок в разные стороны.
    // Каналы серой обложки равны, поэтому она остаётся нейтральной.
    let delta = (p.tint.gbr - p.tint.brg) * (a - b) * 0.16;
    let tint = mix(clamp(p.tint.rgb + delta, vec3f(0.0), vec3f(1.0)), vec3f(1.0), 0.21 * a * b + 0.10 * c);
    let rgb = mix(p.base.rgb, tint, weight);
    return output_color(rgb, mask(v.uv));
}
