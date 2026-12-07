// =====================================================================
// BLE beacon - packet format is DATA_CONTRACT.md section 1 (unchanged).
// company id FF FF | 'Q' 'B' | version 2 | reason | HR | battery | seq | 8-byte chip ID (LE)
// =====================================================================

void bleInit() {
  Bluefruit.autoConnLed(false);
  if (!Bluefruit.begin()) {
    dbg("BLE initialization failed");
    return;
  }
  Bluefruit.setTxPower(4);
  Bluefruit.setName(bleName);
  Bluefruit.ScanResponse.addName();
  Bluefruit.Advertising.restartOnDisconnect(true);
  Bluefruit.Advertising.setFastTimeout(30);
  bleOk = true;
}

uint8_t publishedReason() {
  return (state == ST_ALERT) ? reason : (uint8_t)RS_NONE;
}

void blePublish() {
  if (!bleOk) return;
  uint8_t md[17] = {
    0xFF, 0xFF,          // company id (0xFFFF = test use)
    'Q', 'B',            // magic
    0x02,                // protocol version
    publishedReason(),
    hr,
    batteryPct,
    bleSeq++,
    0                    // eight ID bytes filled below
  };
  for (unsigned i = 0; i < 8; ++i) md[9 + i] = (uint8_t)(deviceId >> (8 * i));

  bool wasRunning = Bluefruit.Advertising.isRunning();
  if (wasRunning) Bluefruit.Advertising.stop();
  Bluefruit.Advertising.clearData();
  // SOS: every 100 ms so rescuers find it fast. Standby (if enabled): every 1 s to save battery.
  if (state == ST_ALERT) Bluefruit.Advertising.setInterval(160, 160);
  else                   Bluefruit.Advertising.setInterval(1600, 1600);
  bool built = Bluefruit.Advertising.addFlags(BLE_GAP_ADV_FLAGS_LE_ONLY_GENERAL_DISC_MODE)
            && Bluefruit.Advertising.addTxPower()
            && Bluefruit.Advertising.addManufacturerData(md, sizeof(md));
  bleAdvOn = built && Bluefruit.Advertising.start(0);
  if (!bleAdvOn) dbg("BLE advertising failed for %s (packet built: %d)", bleName, built);
  else if (!wasRunning) dbg("BLE advertising started: %s", bleName);
  lastBlePublish = millis();
  lastPubReason = publishedReason();
}

void updateBle(uint32_t now) {
  if (!bleOk) return;
  bool shouldAdvertise = (state == ST_ALERT) || (BLE_ADVERTISE_IN_STANDBY != 0);
  if (shouldAdvertise) {
    uint32_t every = (state == ST_ALERT) ? BLE_REFRESH_MS : BLE_STANDBY_REFRESH_MS;
    if (publishedReason() != lastPubReason || now - lastBlePublish >= every) blePublish();
  } else if (bleAdvOn) {
    Bluefruit.Advertising.stop();
    bleAdvOn = false;
    lastPubReason = 0xFF;
    dbg("BLE advertising stopped");
  }
}
