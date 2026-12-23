import crypto from "node:crypto";
import http from "node:http";
import express, { Request, Response, NextFunction } from "express";
import { WebSocketServer, WebSocket } from "ws";

const PORT = Number(process.env.PORT || 8080);
const OPENAI_API_KEY = (process.env.OPENAI_API_KEY || "").trim();
const APP_BACKEND_TOKEN = (process.env.APP_BACKEND_TOKEN || "").trim();
const RELAY_TOKEN = (process.env.RELAY_TOKEN || APP_BACKEND_TOKEN).trim();
const DEFAULT_MODEL = (process.env.DEFAULT_MODEL || "gpt-4.1-mini").trim();
const ALLOWED_MODELS = new Set(
  (process.env.ALLOWED_MODELS || "gpt-4.1-mini,gpt-4.1,gpt-4o-mini,gpt-4o")
    .split(",")
    .map((m) => m.trim())
    .filter(Boolean)
);
const RATE_LIMIT_PER_MIN = Math.max(5, Number(process.env.RATE_LIMIT_PER_MIN || 45));
const MAX_BODY_MB = Math.max(1, Math.min(12, Number(process.env.MAX_BODY_MB || 6)));

const MODEL_PRICING_PER_1M: Record<string, { input: number; output: number }> = {
  "gpt-4.1-mini": { input: 0.4, output: 1.6 },
  "gpt-4.1": { input: 2.0, output: 8.0 },
  "gpt-4o-mini": { input: 0.15, output: 0.6 },
  "gpt-4o": { input: 2.5, output: 10.0 }
};

function safeEqual(a: string, b: string): boolean {
  const bufA = Buffer.from(a, "utf8");
  const bufB = Buffer.from(b, "utf8");
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

function extractBearer(header?: string): string {
  if (!header) return "";
  const match = header.match(/^Bearer\s+(.+)$/i);
  return match ? match[1].trim() : "";
}

function requireAuth(expectedToken: string) {
  return (req: Request, res: Response, next: NextFunction) => {
    if (!expectedToken) {
      res.status(503).json({ error: "APP_BACKEND_TOKEN не задан на сервере." });
      return;
    }
    const candidate = extractBearer(req.header("authorization"));
    if (!candidate || !safeEqual(candidate, expectedToken)) {
      res.status(401).json({ error: "Неавторизованный запрос." });
      return;
    }
    next();
  };
}

// Lightweight per-IP sliding window rate limiter
const hits = new Map<string, number[]>();
function rateLimit(req: Request, res: Response, next: NextFunction) {
  const key = req.ip || req.socket.remoteAddress || "unknown";
  const now = Date.now();
  const windowStart = now - 60_000;
  const list = (hits.get(key) || []).filter((ts) => ts >= windowStart);
  if (list.length >= RATE_LIMIT_PER_MIN) {
    res.status(429).json({ error: "Слишком много запросов. Повторите позже." });
    return;
  }
  list.push(now);
  hits.set(key, list);
  next();
}

const app = express();
app.disable("x-powered-by");
app.use(express.json({ limit: `${MAX_BODY_MB}mb` }));
app.use((_req, res, next) => {
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("X-Frame-Options", "DENY");
  res.setHeader("Referrer-Policy", "no-referrer");
  next();
});

app.get("/health", (_req, res) => {
  res.json({
    status: "ok",
    service: "BR AUTOPILOT ULTIMATE Backend",
    brand: "SALAM_BRAT GAMES",
    openaiConfigured: Boolean(OPENAI_API_KEY),
    defaultModel: DEFAULT_MODEL,
    allowedModels: Array.from(ALLOWED_MODELS)
  });
});

interface AnalyzeBody {
  goal?: string;
  model?: string;
  frame?: {
    frameId?: number;
    width?: number;
    height?: number;
    mimeType?: string;
    imageBase64?: string;
  };
  knownRules?: Array<{
    id: string;
    category: string;
    name: string;
    description: string;
    confidence: number;
    verified: boolean;
  }>;
  previousFeedback?: string | null;
  stepIndex?: number;
}

const SYSTEM_PROMPT = `Ты — модуль анализа экрана для Android-приложения BR AUTOPILOT ULTIMATE (SALAM_BRAT GAMES).
Отвечай СТРОГО валидным JSON без markdown-обёртки со следующими полями:
{
  "goalComplete": boolean,
  "summary": "краткое объяснение на русском",
  "matchedRuleId": string | null,
  "command": null | {
    "type": "tap" | "multi_tap" | "swipe" | "drag" | "hold" | "back" | "wait" | "sequence",
    "x": number (0..1),
    "y": number (0..1),
    "x1": number (0..1),
    "y1": number (0..1),
    "x2": number (0..1),
    "y2": number (0..1),
    "durationMs": number,
    "holdBeforeDragMs": number,
    "count": number,
    "intervalMs": number,
    "steps": array,
    "riskLevel": "normal" | "dangerous",
    "note": string
  }
}
Правила безопасности:
- Все координаты строго нормализованы в [0.0, 1.0].
- Не выдумывай координаты: ориентируйся только на реально видимый скриншот.
- Для покупок, продаж, переводов, удаления или подтверждения важных действий ВСЕГДА ставь "riskLevel": "dangerous".
- Если цель уже выполнена, верни "goalComplete": true и "command": null.`;

app.post("/api/analyze", rateLimit, requireAuth(APP_BACKEND_TOKEN), async (req, res) => {
  if (!OPENAI_API_KEY) {
    res.status(503).json({ error: "OPENAI_API_KEY не настроен на сервере." });
    return;
  }

  const body = (req.body || {}) as AnalyzeBody;
  const goal = String(body.goal || "").trim().slice(0, 500);
  const imageB64 = String(body.frame?.imageBase64 || "").trim();
  const mime = body.frame?.mimeType === "image/png" ? "image/png" : "image/jpeg";
  const requestedModel = String(body.model || DEFAULT_MODEL).trim();
  const model = ALLOWED_MODELS.has(requestedModel) ? requestedModel : DEFAULT_MODEL;

  if (!goal || !imageB64) {
    res.status(400).json({ error: "Требуются поля goal и frame.imageBase64." });
    return;
  }

  const rulesSummary = (body.knownRules || []).slice(0, 25).map((r) => ({
    id: r.id,
    category: r.category,
    name: r.name,
    description: r.description,
    confidence: r.confidence
  }));

  const userPrompt = [
    `Цель: ${goal}`,
    `Шаг: ${Number(body.stepIndex || 1)}`,
    body.previousFeedback ? `Результат прошлого шага: ${String(body.previousFeedback).slice(0, 400)}` : "",
    rulesSummary.length > 0 ? `Проверенные правила: ${JSON.stringify(rulesSummary)}` : "Проверенных правил пока нет."
  ]
    .filter(Boolean)
    .join("\n");

  try {
    const response = await fetch("https://api.openai.com/v1/chat/completions", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${OPENAI_API_KEY}`
      },
      body: JSON.stringify({
        model,
        temperature: 0.2,
        response_format: { type: "json_object" },
        messages: [
          { role: "system", content: SYSTEM_PROMPT },
          {
            role: "user",
            content: [
              { type: "text", text: userPrompt },
              {
                type: "image_url",
                image_url: { url: `data:${mime};base64,${imageB64}`, detail: "low" }
              }
            ]
          }
        ]
      })
    });

    if (!response.ok) {
      const errText = await response.text();
      res.status(response.status).json({
        error: `Ошибка OpenAI API (${response.status}): ${errText.slice(0, 300)}`
      });
      return;
    }

    const data = (await response.json()) as {
      choices?: Array<{ message?: { content?: string } }>;
      usage?: { prompt_tokens?: number; completion_tokens?: number };
    };
    const rawContent = data.choices?.[0]?.message?.content || "{}";
    const parsed = JSON.parse(rawContent) as Record<string, unknown>;

    const promptTokens = data.usage?.prompt_tokens || 0;
    const completionTokens = data.usage?.completion_tokens || 0;
    const rates = MODEL_PRICING_PER_1M[model] || MODEL_PRICING_PER_1M["gpt-4.1-mini"];
    const estimatedCostUsd =
      (promptTokens / 1_000_000) * rates.input +
      (completionTokens / 1_000_000) * rates.output;

    res.json({
      goalComplete: Boolean(parsed.goalComplete),
      summary: typeof parsed.summary === "string" ? parsed.summary : "",
      matchedRuleId: typeof parsed.matchedRuleId === "string" ? parsed.matchedRuleId : null,
      command: parsed.command || null,
      modelUsed: model,
      estimatedCostUsd
    });
  } catch (err) {
    const msg = err instanceof Error ? err.message : "Неизвестная ошибка анализа";
    res.status(502).json({ error: msg });
  }
});

const verificationLog: Array<Record<string, unknown>> = [];
app.post("/api/verify", rateLimit, requireAuth(APP_BACKEND_TOKEN), (req, res) => {
  const entry = { ...(req.body || {}), receivedAt: new Date().toISOString() };
  verificationLog.push(entry);
  if (verificationLog.length > 200) verificationLog.shift();
  res.json({ ok: true });
});

// HTTPS/WSS Device Relay
const server = http.createServer(app);
const wss = new WebSocketServer({ server, path: "/ws/device" });
const connectedDevices = new Set<WebSocket>();

wss.on("connection", (ws, req) => {
  const candidate = extractBearer(req.headers.authorization);
  if (!RELAY_TOKEN || !candidate || !safeEqual(candidate, RELAY_TOKEN)) {
    ws.close(1008, "Unauthorized");
    return;
  }
  connectedDevices.add(ws);
  ws.on("close", () => connectedDevices.delete(ws));
  ws.on("error", () => connectedDevices.delete(ws));
  ws.on("message", (raw) => {
    const text = raw.toString("utf8").slice(0, 65_536);
    // Keepalive echo or relay acknowledgement
    if (text === "ping") {
      ws.send("pong");
    }
  });
});

server.listen(PORT, () => {
  console.log(`BR AUTOPILOT ULTIMATE backend listening on port ${PORT}`);
});
