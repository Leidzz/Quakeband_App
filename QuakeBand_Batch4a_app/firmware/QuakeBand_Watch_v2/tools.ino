// =====================================================================
// Extras: stopwatch, timer, alarm. They never ring during a pre-alert or SOS.
// =====================================================================

uint32_t stopwatchMs() {
  return swAccumMs + (swRunning ? millis() - swStartMs : 0);
}

void stopwatchToggle() {
  if (swRunning) { swAccumMs += millis() - swStartMs; swRunning = false; }
  else           { swStartMs = millis(); swRunning = true; }
}

void stopwatchReset() {
  swRunning = false;
  swAccumMs = 0;
}

uint32_t timerRemaining() {
  if (!timerRunning) return timerLeftMs;
  int32_t left = (int32_t)(timerEndMs - millis());
  return left > 0 ? (uint32_t)left : 0;
}

void timerSet(uint32_t ms) {
  if (timerRunning) return;
  timerSetMs = ms;
  timerLeftMs = ms;
}

void timerToggle() {
  if (timerRunning) { timerLeftMs = timerRemaining(); timerRunning = false; }
  else if (timerLeftMs > 0) { timerEndMs = millis() + timerLeftMs; timerRunning = true; }
}

void timerReset() {
  timerRunning = false;
  timerLeftMs = timerSetMs;
}

void startRing(uint8_t kind) {
  if (state != ST_STANDBY) return;
  ringKind = kind;
  ringStart = millis();
  overlay = OV_RING;
  vibStart(PAT_RING, PAT_LEN(PAT_RING), true);
  wakeScreen();
  dbg(kind == RING_TIMER ? "Timer finished" : "Alarm ringing");
}

void stopRing() {
  if (ringKind == RING_NONE) return;
  ringKind = RING_NONE;
  if (overlay == OV_RING) overlay = OV_NONE;
  vibStop();
  needFull = true;
  lastInteraction = millis();
}

void snoozeAlarm() {
  if (rtcOk) snoozeUnix = rtc.now().unixtime() + SNOOZE_S;
  stopRing();
}

void checkAlarm(const DateTime& t) {
  static int16_t lastMinute = -1;
  int16_t minuteOfDay = t.hour() * 60 + t.minute();
  if (lastMinute < 0) lastMinute = minuteOfDay;   // do not ring right after power-on
  if (minuteOfDay != lastMinute) {
    lastMinute = minuteOfDay;
    if (cfg.alarmOn && t.hour() == cfg.alarmH && t.minute() == cfg.alarmM) startRing(RING_ALARM);
  }
  if (snoozeUnix != 0 && t.unixtime() >= snoozeUnix) {
    snoozeUnix = 0;
    startRing(RING_ALARM);
  }
}

void updateTools(uint32_t now) {
  if (timerRunning && timerRemaining() == 0) {
    timerRunning = false;
    timerLeftMs = timerSetMs;          // ready to run again
    startRing(RING_TIMER);
  }
  if (ringKind != RING_NONE && now - ringStart >= RING_MAX_MS) stopRing();
}
