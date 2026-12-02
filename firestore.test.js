const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_trader_123";
const BOB_UID = "bob_trader_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validBotConfigPayload(uid, now) {
  return {
    userId: uid,
    botRunning: true,
    strategyName: "VWAP Precision Scalp",
    strategyMode: "VWAP_EMA_SCALP",
    timeframe: "M1",
    lotSize: 0.15,
    maxRiskPercent: 1.0,
    maxDailyDrawdownPercent: 3.0,
    stopLossAtrMult: 1.2,
    takeProfitAtrMult: 0.9,
    trailingStopPips: 12.0,
    maxSpreadPips: 3.2,
    emaFastPeriod: 8,
    emaSlowPeriod: 21,
    rsiPeriod: 7,
    sessionFilter: "LONDON_NY",
    cloudServerRegion: "SG-LOW-LATENCY",
    heartbeatLatencyMs: 14,
    telegramAlertsEnabled: true,
    pushAlertsEnabled: true,
    mt5BridgeUrl: "https://mt5-bridge.example.com/api",
    mt5AccountLogin: "51029481",
    encryptedSecretsBlob: "v1:iv_base64:cipher_base64",
    tradeDirection: "BOTH",
    autoSelectBestStrategy: true,
    createdAt: now,
    updatedAt: now,
  };
}

function validTradeLogPayload(uid, now) {
  return {
    userId: uid,
    symbol: "XAUUSD",
    side: "BUY",
    entryPrice: 2654.40,
    exitPrice: 2656.20,
    lotSize: 0.15,
    stopLoss: 2652.10,
    takeProfit: 2656.20,
    profitUsd: 27.0,
    pips: 18.0,
    win: true,
    executionLatencyMs: 12,
    strategyTag: "VWAP_EMA_SCALP",
    telegramNotified: true,
    executionSource: "QUANT_ENGINE",
    createdAt: now,
    updatedAt: now,
  };
}

function validBacktestPayload(uid, now) {
  return {
    userId: uid,
    strategyName: "VWAP Precision Scalp",
    timeframe: "M1",
    periodDays: 90,
    totalTrades: 420,
    winRatePercent: 93.8,
    profitFactor: 3.42,
    maxDrawdownPercent: 2.1,
    netProfitUsd: 4820.5,
    sharpeRatio: 2.95,
    spreadPips: 1.8,
    createdAt: now,
    updatedAt: now,
  };
}

function validAiStrategyPayload(uid, now) {
  return {
    userId: uid,
    title: "London Liquidity Micro-Scalp",
    marketRegime: "Low Volatility Mean-Reversion",
    rationale: "Tight spread + EMA8/21 alignment favors micro-pullback entries.",
    emaFast: 8,
    emaSlow: 21,
    rsiPeriod: 7,
    stopLossAtrMult: 1.1,
    takeProfitAtrMult: 0.85,
    maxSpreadPips: 2.8,
    estimatedWinRate: 94.1,
    confidenceScore: 91,
    recommendedDirection: "LONG_ONLY",
    recommendedMode: "VWAP_EMA_SCALP",
    createdAt: now,
    updatedAt: now,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated requests are denied across all collections", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("bot_config").get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("trade_logs").get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("backtests").get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("ai_strategies").get());
  await assertFails(
    unauth.collection("users").doc(ALICE_UID).collection("bot_config").doc("primary").set(validBotConfigPayload(ALICE_UID, past))
  );
});

test("Owner can create, read, list, and partially update BotConfig", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const ref = aliceDb.collection("users").doc(ALICE_UID).collection("bot_config").doc("primary");

  await assertSucceeds(ref.set(validBotConfigPayload(ALICE_UID, created)));
  await assertSucceeds(ref.get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("bot_config").get());

  // Partial update on mutable fields succeeds (including Long/Short & autoSelect)
  await assertSucceeds(
    ref.update({
      botRunning: false,
      lotSize: 0.25,
      tradeDirection: "SHORT_ONLY",
      autoSelectBestStrategy: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid tradeDirection enum fails
  await assertFails(
    ref.update({
      tradeDirection: "INVALID_BIAS",
      updatedAt: new Date(Date.now() - 800),
    })
  );

  // Immutable createdAt mutation fails
  await assertFails(
    ref.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Shadow extra field fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("bot_config").doc("secondary").set({
      ...validBotConfigPayload(ALICE_UID, created),
      id: "secondary",
    })
  );
});

test("Owner can create/list TradeLog, BacktestRun, and AiStrategy with Kotlin parity", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 3000);

  const tradeRef = aliceDb.collection("users").doc(ALICE_UID).collection("trade_logs").doc("trade_01");
  await assertSucceeds(tradeRef.set(validTradeLogPayload(ALICE_UID, past)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("trade_logs").get());
  await assertSucceeds(tradeRef.update({ telegramNotified: true, updatedAt: new Date(Date.now() - 500) }));

  // Tampered future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("trade_logs").doc("trade_future").set(
      validTradeLogPayload(ALICE_UID, new Date(Date.now() + 60000))
    )
  );

  const btRef = aliceDb.collection("users").doc(ALICE_UID).collection("backtests").doc("bt_01");
  await assertSucceeds(btRef.set(validBacktestPayload(ALICE_UID, past)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("backtests").get());

  const aiRef = aliceDb.collection("users").doc(ALICE_UID).collection("ai_strategies").doc("ai_01");
  await assertSucceeds(aiRef.set(validAiStrategyPayload(ALICE_UID, past)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("ai_strategies").get());
});

test("Cross-user reads and writes are strictly denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 3000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("bot_config").doc("primary").set(validBotConfigPayload(ALICE_UID, past))
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("bot_config").doc("primary").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("bot_config").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("bot_config").doc("primary").update({
      botRunning: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("trade_logs").doc("hijack").set(validTradeLogPayload(BOB_UID, past))
  );
});
