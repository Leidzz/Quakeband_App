// =====================================================================
// Settings in flash (InternalFS). Saved a few seconds after a change and
// every 10 minutes when the step count moved, so flash wear stays low.
// =====================================================================
using namespace Adafruit_LittleFS_Namespace;

const char* SETTINGS_FILE = "/qb_settings.bin";

uint32_t settingsCheck(const Settings& s) {
  const uint8_t* p = (const uint8_t*)&s;
  uint32_t h = 2166136261UL;                      // FNV-1a over everything except the check field
  for (size_t i = 0; i < offsetof(Settings, check); i++) { h ^= p[i]; h *= 16777619UL; }
  return h;
}

void defaultSettings() {
  memset(&cfg, 0, sizeof(cfg));
  cfg.magic = SETTINGS_MAGIC;
  cfg.version = 3;
  cfg.alarmH = 6;
  cfg.alarmM = 0;
  cfg.alarmOn = 0;
  cfg.stepGoal = STEP_GOAL_DEFAULT;
  cfg.brightness = 1;                              // Medium
  cfg.timeoutIdx = 1;                              // 15 s
  cfg.raiseWake = ENABLE_RAISE_TO_WAKE ? 1 : 0;
  cfg.clock24 = CLOCK_12H ? 0 : 1;
  cfg.tapVibe = 1;
  cfg.faceStyle = FACE_DIGITAL;
}

void loadSettings() {
  defaultSettings();
  if (!fsOk) return;
  File f(InternalFS);
  Settings s;
  if (f.open(SETTINGS_FILE, FILE_O_READ)) {
    bool ok = f.read((uint8_t*)&s, sizeof(s)) == (int)sizeof(s);
    f.close();
    if (ok && s.magic == SETTINGS_MAGIC && s.check == settingsCheck(s)) {
      cfg = s;
      steps = cfg.steps;                           // everySecond() resets it if the day changed
      dbg("Settings loaded: alarm %02u:%02u %s, goal %u, steps %lu",
          cfg.alarmH, cfg.alarmM, cfg.alarmOn ? "on" : "off", cfg.stepGoal, (unsigned long)steps);
      return;
    }
  }
  dbg("Settings: using defaults");
}

void saveSettings() {
  cfgDirty = false;
  if (!fsOk) return;
  cfg.steps = steps;
  cfg.check = settingsCheck(cfg);
  InternalFS.remove(SETTINGS_FILE);
  File f(InternalFS);
  if (f.open(SETTINGS_FILE, FILE_O_WRITE)) {
    f.write((const uint8_t*)&cfg, sizeof(cfg));
    f.close();
  } else dbg("Settings save failed");
}

void markDirty() {
  cfgDirty = true;
  cfgChangedMs = millis();
  needFull = true;
}
