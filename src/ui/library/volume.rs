//! Громкость между запусками: что пишется в `config.toml`, как читается и как
//! доходит до плеера.

use super::{Library, still_volume, volume_percent};
use crate::player::Command;
use crate::storage::config::Config;

/// Громкость при первом запуске, проценты.
pub(super) const START_PERCENT: u32 = 70;

/// Громкость и «без звука», как они запоминаются.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct VolumePrefs {
    /// Сама громкость, 0–100, и при выключенном звуке.
    pub percent: u32,
    pub muted: bool,
}

impl Default for VolumePrefs {
    fn default() -> Self {
        Self {
            percent: START_PERCENT,
            muted: false,
        }
    }
}

impl VolumePrefs {
    /// Нет значения — по умолчанию, вне пределов — зажимается. Нулевая
    /// громкость — это «без звука».
    pub fn from_config(config: &Config) -> Self {
        let default = Self::default();
        let percent = config.volume.map_or(default.percent, |value| {
            u32::try_from(value.clamp(0, 100)).unwrap_or(default.percent)
        });
        Self {
            percent,
            muted: config.muted.unwrap_or(default.muted) || percent == 0,
        }
    }

    pub fn write(self, config: &mut Config) {
        config.volume = Some(i64::from(self.percent));
        config.muted = Some(self.muted);
    }
}

impl Library {
    /// Громкость, какой её запомнить.
    pub fn volume_prefs(&self) -> VolumePrefs {
        let percent = volume_percent(self.player.volume, false);
        VolumePrefs {
            percent,
            muted: self.player.muted || percent == 0,
        }
    }

    /// Громкость прошлого запуска: ползунок встаёт сразу, без анимации.
    pub fn set_volume(&mut self, prefs: VolumePrefs) {
        // Не больше 100, потери при приведении нет.
        self.player.volume = prefs.percent.min(100) as f32 / 100.0;
        self.player.muted = prefs.muted || prefs.percent == 0;
        self.motion.volume = still_volume(self.player.gain());
        self.send(Command::Volume(self.player.gain()));
    }
}
