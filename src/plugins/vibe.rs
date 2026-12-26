//! VibeColorizer: цвет «Моей волны» и спектра под обложку играющего трека
//! (из любого источника, не только из волны).
//!
//! Сначала ищем преобладающий насыщенный оттенок на обложке. Если обложки
//! нет или она чёрно-белая, берём цвета и оттенок из метаданных трека.

use iced::Color;

/// Насыщенность и светлота цвета из оттенка: умеренные, чтобы на чёрном
/// выглядело как акцент, а не кислотно.
const HUE_SATURATION: f32 = 0.55;
const HUE_LIGHTNESS: f32 = 0.5;
/// Пределы светлоты читаемого цвета и минимальная насыщенность у цветных.
const MIN_LIGHTNESS: f32 = 0.53;
const MAX_LIGHTNESS: f32 = 0.76;
const MIN_SATURATION: f32 = 0.64;
/// Ниже этой яркости (как её видит глаз) цвет кажется тёмным: синий и
/// фиолетовый при той же светлоте заметно темнее остальных.
const MIN_LUMINANCE: f32 = 0.17;
const LIGHTNESS_STEP: f32 = 0.01;
/// Цвета из метаданных ниже этой насыщенности считаем серыми и пропускаем.
const GRAY_BELOW: f32 = 0.08;

/// Источники цвета играющего трека.
#[derive(Debug, Clone, Copy, Default)]
pub struct Sources<'a> {
    pub accent: Option<&'a str>,
    pub average: Option<&'a str>,
    pub hue: Option<f64>,
    /// Доминирующий цвет обложки (RGB).
    pub cover: Option<[u8; 3]>,
}

/// Цвет трека. `None` — ни один источник не дал цвета.
pub fn pick(sources: Sources<'_>) -> Option<Color> {
    // Цвет обложки на серость не проверяем: это уже сделал `dominant_rgb`,
    // и слабый общий оттенок тоже годится.
    let colored = |color: &Color| to_hsl(*color).1 >= GRAY_BELOW;
    let color = sources
        .cover
        .map(rgb8)
        .or_else(|| sources.accent.and_then(parse_hex).filter(colored))
        .or_else(|| sources.average.and_then(parse_hex).filter(colored))
        .or_else(|| sources.hue.and_then(from_hue))?;
    Some(lift(Color { a: 1.0, ..color }))
}

/// `#RRGGBB` или `#RRGGBBAA`.
pub fn parse_hex(text: &str) -> Option<Color> {
    let digits = text.strip_prefix('#')?;
    if !matches!(digits.len(), 6 | 8) || !digits.bytes().all(|byte| byte.is_ascii_hexdigit()) {
        return None;
    }
    let byte = |at: usize| {
        digits
            .get(at..at + 2)
            .and_then(|pair| u8::from_str_radix(pair, 16).ok())
    };
    let alpha = if digits.len() == 8 { byte(6)? } else { u8::MAX };
    Some(Color::from_rgba8(
        byte(0)?,
        byte(2)?,
        byte(4)?,
        f32::from(alpha) / 255.0,
    ))
}

/// Цвет из оттенка в градусах.
pub fn from_hue(hue: f64) -> Option<Color> {
    if !hue.is_finite() {
        return None;
    }
    let degrees = hue.rem_euclid(360.0) as f32;
    Some(from_hsl(degrees, HUE_SATURATION, HUE_LIGHTNESS))
}

/// Приводит цвет к яркому и читаемому на чёрном: насыщенность не ниже
/// минимума, светлота в пределах, тёмные оттенки светлее. У чисто серого
/// оттенка нет, насыщать его нечем.
pub fn lift(color: Color) -> Color {
    let (hue, saturation, lightness) = to_hsl(color);
    let saturation = if saturation > 0.0 {
        saturation.max(MIN_SATURATION)
    } else {
        0.0
    };
    let mut lightness = lightness.clamp(MIN_LIGHTNESS, MAX_LIGHTNESS);
    let mut lifted = from_hsl(hue, saturation, lightness);
    while lifted.relative_luminance() < MIN_LUMINANCE && lightness < MAX_LIGHTNESS {
        lightness = (lightness + LIGHTNESS_STEP).min(MAX_LIGHTNESS);
        lifted = from_hsl(hue, saturation, lightness);
    }
    Color {
        a: color.a,
        ..lifted
    }
}

/// Преобладающий насыщенный оттенок обложки. Разные по яркости участки
/// одного цвета голосуют вместе; соседние сектора объединяем по кругу, чтобы
/// красный не терял голоса на стыке. Яркое пятно важнее большого блёклого
/// поля. Серый не возвращаем: `None` — обложка чёрно-белая.
pub fn dominant_rgb(pixels: &[u8]) -> Option<[u8; 3]> {
    const SECTORS: usize = 36;
    #[derive(Default, Clone, Copy)]
    struct Bin {
        votes: u64,
        /// Сумма `votes * range`: по ней выбираем группу.
        weight: u64,
        /// Сумма `votes * range²`: вес пикселя в среднем цвете.
        purity: u64,
        sum: [u64; 3],
    }
    let mut bins = [Bin::default(); SECTORS];
    let mut total = 0_u64;
    for &[r, g, b, a] in pixels.as_chunks::<4>().0 {
        if a == 0 {
            continue;
        }
        let votes = u64::from(a);
        total += votes;
        let high = r.max(g).max(b);
        let range = high - r.min(g).min(b);
        if high < 60 || range < 24 {
            continue;
        }
        // Десять градусов на сектор. Считаем в целых числах с округлением.
        let (base, diff) = if high == r {
            (0, i32::from(g) - i32::from(b))
        } else if high == g {
            (12, i32::from(b) - i32::from(r))
        } else {
            (24, i32::from(r) - i32::from(g))
        };
        let span = i32::from(range);
        let sector = (base + (6 * diff + span / 2).div_euclid(span)).rem_euclid(36);
        let bin = bins.get_mut(usize::try_from(sector).ok()?)?;
        bin.votes += votes;
        bin.weight += votes * u64::from(range);
        // Внутри победившей группы отдаём больше веса чистым оттенкам.
        let purity = votes * u64::from(range) * u64::from(range);
        bin.purity += purity;
        for (sum, value) in bin.sum.iter_mut().zip([r, g, b]) {
            *sum += purity * u64::from(value);
        }
    }
    if total == 0 {
        return None;
    }
    let best = (0..SECTORS)
        .map(|start| {
            let mut group = Bin::default();
            for bin in bins.iter().cycle().skip(start).take(3) {
                group.votes += bin.votes;
                group.weight += bin.weight;
                group.purity += bin.purity;
                for (sum, value) in group.sum.iter_mut().zip(bin.sum) {
                    *sum += value;
                }
            }
            group
        })
        .max_by_key(|group| group.weight)?;
    // Заметная часть обложки (от 1/40) или маленькое, но яркое пятно
    // (от 1/200 со средним размахом каналов от 70).
    let large = best.votes * 40 >= total;
    let vivid = best.votes * 200 >= total && best.weight >= best.votes * 70;
    if (large || vivid) && best.purity > 0 {
        return Some(
            best.sum
                .map(|sum| u8::try_from(sum / best.purity).unwrap_or(u8::MAX)),
        );
    }
    // Ярких цветов нет: годится слабый общий оттенок всей обложки.
    let average = average_rgb(pixels)?;
    let [r, g, b] = average;
    let high = r.max(g).max(b);
    let range = high - r.min(g).min(b);
    (range >= 5 && u16::from(range) * 16 >= u16::from(high)).then_some(average)
}

/// Средний цвет по пикселям RGBA. Полностью прозрачные не считаются.
pub fn average_rgb(pixels: &[u8]) -> Option<[u8; 3]> {
    let (mut r, mut g, mut b, mut count) = (0u64, 0u64, 0u64, 0u64);
    for [red, green, blue, alpha] in pixels.as_chunks::<4>().0 {
        if *alpha == 0 {
            continue;
        }
        r += u64::from(*red);
        g += u64::from(*green);
        b += u64::from(*blue);
        count += 1;
    }
    if count == 0 {
        return None;
    }
    let mean = |total: u64| u8::try_from(total / count).unwrap_or(u8::MAX);
    Some([mean(r), mean(g), mean(b)])
}

fn rgb8([r, g, b]: [u8; 3]) -> Color {
    Color::from_rgb8(r, g, b)
}

/// Цвет в HSL: оттенок в градусах, остальное от 0 до 1.
fn to_hsl(color: Color) -> (f32, f32, f32) {
    let (r, g, b) = (color.r, color.g, color.b);
    let max = r.max(g).max(b);
    let min = r.min(g).min(b);
    let lightness = (max + min) / 2.0;
    let delta = max - min;
    if delta <= f32::EPSILON {
        return (0.0, 0.0, lightness);
    }
    let saturation = delta / (1.0 - (2.0 * lightness - 1.0).abs()).max(f32::EPSILON);
    let hue = if (max - r).abs() <= f32::EPSILON {
        ((g - b) / delta).rem_euclid(6.0)
    } else if (max - g).abs() <= f32::EPSILON {
        (b - r) / delta + 2.0
    } else {
        (r - g) / delta + 4.0
    };
    (hue * 60.0, saturation.clamp(0.0, 1.0), lightness)
}

fn from_hsl(hue: f32, saturation: f32, lightness: f32) -> Color {
    let chroma = (1.0 - (2.0 * lightness - 1.0).abs()) * saturation;
    let sector = hue.rem_euclid(360.0) / 60.0;
    let x = chroma * (1.0 - (sector.rem_euclid(2.0) - 1.0).abs());
    let (r, g, b) = match sector {
        s if s < 1.0 => (chroma, x, 0.0),
        s if s < 2.0 => (x, chroma, 0.0),
        s if s < 3.0 => (0.0, chroma, x),
        s if s < 4.0 => (0.0, x, chroma),
        s if s < 5.0 => (x, 0.0, chroma),
        _ => (chroma, 0.0, x),
    };
    let m = lightness - chroma / 2.0;
    Color::from_rgb(r + m, g + m, b + m)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn close(a: Color, b: Color) -> bool {
        (a.r - b.r).abs() < 0.01 && (a.g - b.g).abs() < 0.01 && (a.b - b.b).abs() < 0.01
    }

    #[test]
    fn hex_with_and_without_alpha() {
        assert!(close(
            parse_hex("#3A7BD5").unwrap(),
            Color::from_rgb8(0x3A, 0x7B, 0xD5)
        ));
        let with_alpha = parse_hex("#FF000080").unwrap();
        assert!((with_alpha.a - 128.0 / 255.0).abs() < 0.001);
        assert_eq!(parse_hex("#FF0000").unwrap().a, 1.0);
        for bad in ["", "3A7BD5", "#12345", "#GGGGGG", "#1234567", "rgb(1,2,3)"] {
            assert_eq!(parse_hex(bad), None, "{bad}");
        }
    }

    #[test]
    fn hue_gives_moderate_color() {
        let red = from_hue(0.0).unwrap();
        assert!(red.r > red.g && red.r > red.b);
        let blue = from_hue(240.0).unwrap();
        assert!(blue.b > blue.r && blue.b > blue.g);
        // Оттенок по кругу: 360 — как 0, отрицательный — тоже.
        assert!(close(from_hue(360.0).unwrap(), red));
        assert!(close(from_hue(-120.0).unwrap(), blue));
        assert_eq!(from_hue(f64::NAN), None);
        // Не кислотный: ни один канал не выходит в 1.0 целиком.
        assert!(red.r < 0.95);
    }

    #[test]
    fn dark_and_gray_colors_are_lifted() {
        let dark = lift(Color::from_rgb8(0x10, 0x18, 0x20));
        let (_, saturation, lightness) = to_hsl(dark);
        assert!(lightness >= MIN_LIGHTNESS - 0.01, "{lightness}");
        assert!(saturation >= MIN_SATURATION - 0.01, "{saturation}");
        // Слишком светлый — темнее.
        let (_, _, light) = to_hsl(lift(Color::WHITE));
        assert!(light <= MAX_LIGHTNESS + 0.01);
        // Чисто серый остаётся серым (не краснеет), но светлеет.
        let gray = lift(Color::from_rgb8(0x20, 0x20, 0x20));
        assert!((gray.r - gray.g).abs() < 0.01 && (gray.g - gray.b).abs() < 0.01);
        assert!(gray.r > 0.3);
        // Почти серый с оттенком насыщается.
        let (_, saturation, _) = to_hsl(lift(Color::from_rgb8(130, 135, 147)));
        assert!(saturation >= MIN_SATURATION - 0.01, "{saturation}");
        // Читаемый цвет не меняется.
        let good = Color::from_rgb8(0x3A, 0x7B, 0xD5);
        assert!(close(lift(good), good));
    }

    #[test]
    fn sources_are_tried_in_order() {
        let all = Sources {
            accent: Some("#FF0000"),
            average: Some("#0000FF"),
            hue: Some(120.0),
            cover: Some([0, 255, 0]),
        };
        let green = pick(all).unwrap();
        assert!(green.g > green.r && green.g > green.b);
        let all = Sources { cover: None, ..all };
        let red = pick(all).unwrap();
        assert!(red.r > red.b);
        let no_accent = pick(Sources {
            accent: None,
            ..all
        })
        .unwrap();
        assert!(no_accent.b > no_accent.r);
        // Плохой hex пропускается, берётся следующий источник.
        let bad = pick(Sources {
            accent: Some("красный"),
            average: None,
            ..all
        })
        .unwrap();
        assert!(bad.g > bad.r && bad.g > bad.b);
        let cover = pick(Sources {
            accent: None,
            average: None,
            hue: None,
            cover: Some([0, 0, 255]),
        })
        .unwrap();
        assert!(cover.b > cover.r);
        assert_eq!(pick(Sources::default()), None);
    }

    #[test]
    fn dominant_counts_hues_across_shadows_and_red_boundary() {
        let mut pixels = [12, 12, 12, 255].repeat(30);
        pixels.extend([220, 28, 12, 255].repeat(5));
        pixels.extend([190, 12, 28, 255].repeat(5));
        pixels.extend([12, 30, 240, 255].repeat(8));
        pixels.extend([0, 255, 12, 0].repeat(50));
        let [r, g, b] = dominant_rgb(&pixels).unwrap();
        assert!(r >= 190 && g <= 28 && b <= 28);
    }

    #[test]
    fn gray_is_never_returned() {
        assert_eq!(dominant_rgb(&[85, 85, 85, 255].repeat(100)), None);
        assert_eq!(dominant_rgb(&[]), None);
        assert_eq!(dominant_rgb(&[255, 0, 0, 0]), None);
        // Несколько блёклых цветных пикселей на сером — не цвет.
        let mut pixels = [85, 85, 85, 255].repeat(100);
        pixels.extend([120, 90, 90, 255]);
        assert_eq!(dominant_rgb(&pixels), None);
        // Маленькое, но яркое пятно (красная надпись) — цвет.
        let mut pixels = [85, 85, 85, 255].repeat(100);
        pixels.extend([255, 0, 0, 255]);
        assert_eq!(dominant_rgb(&pixels), Some([255, 0, 0]));
    }

    #[test]
    fn bright_spot_beats_large_dull_field() {
        let mut pixels = [110, 80, 80, 255].repeat(60);
        pixels.extend([20, 40, 230, 255].repeat(12));
        assert_eq!(dominant_rgb(&pixels), Some([20, 40, 230]));
    }

    #[test]
    fn faint_cast_gives_the_overall_tint() {
        let pixels = [130, 135, 147, 255].repeat(100);
        assert_eq!(dominant_rgb(&pixels), Some([130, 135, 147]));
        let color = pick(Sources {
            cover: dominant_rgb(&pixels),
            ..Sources::default()
        })
        .unwrap();
        assert!(color.b > color.g && color.g > color.r, "{color:?}");
    }

    #[test]
    fn gray_metadata_is_skipped() {
        let grays = Sources {
            accent: Some("#808080"),
            average: Some("#202021"),
            hue: Some(240.0),
            cover: None,
        };
        let blue = pick(grays).unwrap();
        assert!(blue.b > blue.r && blue.b > blue.g);
        assert_eq!(pick(Sources { hue: None, ..grays }), None);
    }

    #[test]
    fn every_hue_is_lifted_to_readable_brightness() {
        for hue in (0..360).step_by(5) {
            let dark = from_hsl(hue as f32, 1.0, 0.1);
            let color = lift(dark);
            let (_, _, lightness) = to_hsl(color);
            assert!(
                color.relative_luminance() >= MIN_LUMINANCE || lightness >= MAX_LIGHTNESS - 0.001,
                "{hue}: {color:?}"
            );
        }
    }

    #[test]
    fn average_of_pixels() {
        let pixels = [255, 0, 0, 255, 0, 0, 255, 255, 9, 9, 9, 0];
        // Прозрачный пиксель не считается.
        assert_eq!(average_rgb(&pixels), Some([127, 0, 127]));
        assert_eq!(average_rgb(&[]), None);
        assert_eq!(average_rgb(&[1, 2, 3, 0]), None);
    }
}
