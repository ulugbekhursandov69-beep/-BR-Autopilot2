import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { setTimeout as sleep } from "node:timers/promises";
import WebSocket from "ws";

const port = 18081;
const baseUrl = `http://127.0.0.1:${port}`;
const token = "br-autopilot-integration-test-token";
let server;
let connectedDevice;

before(async () => {
  server = spawn(process.execPath, ["dist/server.js"], {
    cwd: process.cwd(),
    env: {
      ...process.env,
      PORT: String(port),
      APP_BACKEND_TOKEN: token,
      RELAY_TOKEN: "br-autopilot-relay-test-token",
      RELAY_API_TOKEN: "br-autopilot-relay-api-test-token",
      OPENAI_API_KEY: ""
    },
    stdio: ["ignore", "pipe", "pipe"]
  });

  let ready = false;
  for (let attempt = 0; attempt < 50; attempt += 1) {
    if (server.exitCode !== null) {
      throw new Error("Backend process exited before becoming ready.");
    }
    try {
      const response = await fetch(`${baseUrl}/health`);
      if (response.ok) {
        ready = true;
        break;
      }
    } catch {
      // The listener is not ready yet.
    }
    await sleep(200);
  }
  assert.equal(ready, true, "Backend did not start within 10 seconds.");
});

after(() => {
  if (connectedDevice && connectedDevice.readyState === WebSocket.OPEN) connectedDevice.close();
  if (server && server.exitCode === null) server.kill("SIGTERM");
});

test("GET /health reports backend status without exposing secrets", async () => {
  const response = await fetch(`${baseUrl}/health`);
  const body = await response.json();
  assert.equal(response.status, 200);
  assert.equal(body.status, "ok");
  assert.equal(body.openaiConfigured, false);
  assert.equal(JSON.stringify(body).includes(token), false);
});

test("POST /api/verify rejects missing bearer token", async () => {
  const response = await fetch(`${baseUrl}/api/verify`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ frameId: 1, status: "ok" })
  });
  assert.equal(response.status, 401);
});

test("POST /api/verify accepts valid bearer token", async () => {
  const response = await fetch(`${baseUrl}/api/verify`, {
    method: "POST",
    headers: {
      authorization: `Bearer ${token}`,
      "content-type": "application/json"
    },
    body: JSON.stringify({ frameId: 1, status: "ok" })
  });
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { ok: true });
});

test("POST /api/analyze reports missing server-side OpenAI key", async () => {
  const response = await fetch(`${baseUrl}/api/analyze`, {
    method: "POST",
    headers: {
      authorization: `Bearer ${token}`,
      "content-type": "application/json"
    },
    body: JSON.stringify({ goal: "test", frame: { imageBase64: "AA==" } })
  });
  assert.equal(response.status, 503);
  const body = await response.json();
  assert.match(body.error, /OPENAI_API_KEY/);
});

test("WebSocket relay rejects invalid bearer tokens", async () => {
  const ws = new WebSocket(`ws://127.0.0.1:${port}/ws/device`, {
    headers: { authorization: "Bearer invalid-token" }
  });
  const closeCode = await new Promise((resolve, reject) => {
    ws.once("close", (code) => resolve(code));
    ws.once("error", reject);
    const timeout = setTimeout(() => reject(new Error("WebSocket did not close after invalid auth.")), 3000);
    timeout.unref();
  });
  assert.equal(closeCode, 1008);
});

test("relay API rejects commands when no Android device is connected", async () => {
  const response = await fetch(`${baseUrl}/api/relay/command`, {
    method: "POST",
    headers: {
      authorization: "Bearer br-autopilot-relay-api-test-token",
      "content-type": "application/json"
    },
    body: JSON.stringify({ type: "wait", durationMs: 1 })
  });
  assert.equal(response.status, 503);
});

test("authenticated WebSocket device receives ping and returns pong", async () => {
  connectedDevice = new WebSocket(`ws://127.0.0.1:${port}/ws/device`, {
    headers: { authorization: "Bearer br-autopilot-relay-test-token" }
  });
  await new Promise((resolve, reject) => {
    connectedDevice.once("open", resolve);
    connectedDevice.once("error", reject);
  });
  const pong = new Promise((resolve, reject) => {
    connectedDevice.once("message", (data) => resolve(data.toString()));
    connectedDevice.once("error", reject);
  });
  connectedDevice.send("ping");
  assert.equal(await pong, "pong");
});

test("relay API dispatches a command and returns the correlated device result", async () => {
  const incoming = new Promise((resolve, reject) => {
    connectedDevice.once("message", (data) => {
      try { resolve(JSON.parse(data.toString())); } catch (error) { reject(error); }
    });
  });
  const responsePromise = fetch(`${baseUrl}/api/relay/command`, {
    method: "POST",
    headers: {
      authorization: "Bearer br-autopilot-relay-api-test-token",
      "content-type": "application/json"
    },
    body: JSON.stringify({ type: "wait", durationMs: 1 })
  });
  const command = await incoming;
  assert.equal(command.type, "wait");
  assert.equal(typeof command.id, "string");
  connectedDevice.send(JSON.stringify({
    event: "result",
    result: { commandId: command.id, status: "ok", message: "verified" }
  }));
  const response = await responsePromise;
  const body = await response.json();
  assert.equal(response.status, 200);
  assert.equal(body.commandId, command.id);
  assert.equal(body.result.status, "ok");
});

test("relay rejects commands with out-of-range coordinates before dispatch", async () => {
  const response = await fetch(`${baseUrl}/api/relay/command`, {
    method: "POST",
    headers: {
      authorization: "Bearer br-autopilot-relay-api-test-token",
      "content-type": "application/json"
    },
    body: JSON.stringify({ type: "tap", x: 1.5, y: 0.5 })
  });
  assert.equal(response.status, 400);
  assert.match((await response.json()).detail, /диапазон/);
});

test("relay never trusts remote confirmedByUser=true", async () => {
  const incoming = new Promise((resolve, reject) => {
    connectedDevice.once("message", (data) => {
      try { resolve(JSON.parse(data.toString())); } catch (error) { reject(error); }
    });
  });
  const responsePromise = fetch(`${baseUrl}/api/relay/command`, {
    method: "POST",
    headers: {
      authorization: "Bearer br-autopilot-relay-api-test-token",
      "content-type": "application/json"
    },
    body: JSON.stringify({
      type: "tap", x: 0.5, y: 0.5,
      riskLevel: "dangerous", confirmedByUser: true
    })
  });
  const command = await incoming;
  assert.equal(command.riskLevel, "dangerous");
  assert.equal(command.confirmedByUser, false);
  connectedDevice.send(JSON.stringify({
    event: "result",
    result: { commandId: command.id, status: "needs_confirmation", message: "manual confirmation required" }
  }));
  const response = await responsePromise;
  assert.equal(response.status, 200);
});

test("relay rejects unknown risk levels", async () => {
  const response = await fetch(`${baseUrl}/api/relay/command`, {
    method: "POST",
    headers: {
      authorization: "Bearer br-autopilot-relay-api-test-token",
      "content-type": "application/json"
    },
    body: JSON.stringify({ type: "back", riskLevel: "trusted" })
  });
  assert.equal(response.status, 400);
});
