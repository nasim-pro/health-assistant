import { DynamoDBClient } from "@aws-sdk/client-dynamodb";
import { DynamoDBDocumentClient, PutCommand, QueryCommand } from "@aws-sdk/lib-dynamodb";

const db = DynamoDBDocumentClient.from(new DynamoDBClient({}));
const table = process.env.TABLE_NAME!;
type Event = { requestContext?: { http?: { method?: string }; authorizer?: { jwt?: { claims?: Record<string, unknown> } } }; body?: string | null; queryStringParameters?: Record<string, string | undefined> };
type Observation = { id: string; type: "heart_rate" | "sleep" | "steps"; startTime: string; endTime?: string; value: number; unit: string; source?: string };

function json(statusCode: number, body: unknown) {
  return { statusCode, headers: { "content-type": "application/json", "cache-control": "no-store" }, body: JSON.stringify(body) };
}
function validObservation(value: unknown): value is Observation {
  if (!value || typeof value !== "object") return false;
  const x = value as Record<string, unknown>;
  return typeof x.id === "string" && x.id.length > 0 && x.id.length <= 128 &&
    ["heart_rate", "sleep", "steps"].includes(String(x.type)) &&
    typeof x.startTime === "string" && Number.isFinite(Date.parse(x.startTime)) &&
    typeof x.value === "number" && Number.isFinite(x.value) && x.value >= 0 &&
    typeof x.unit === "string" && x.unit.length <= 24 &&
    (x.endTime === undefined || (typeof x.endTime === "string" && Number.isFinite(Date.parse(x.endTime))));
}

export async function handler(event: Event) {
  const userId = event.requestContext?.authorizer?.jwt?.claims?.sub;
  if (typeof userId !== "string" || !userId) return json(401, { error: "Unauthorized" });
  const method = event.requestContext?.http?.method;
  if (method === "POST") {
    let payload: unknown;
    try { payload = JSON.parse(event.body ?? "{}"); } catch { return json(400, { error: "Body must be valid JSON" }); }
    const observations = (payload as { observations?: unknown })?.observations;
    if (!Array.isArray(observations) || observations.length < 1 || observations.length > 100 || !observations.every(validObservation)) {
      return json(400, { error: "Send 1 to 100 valid observations" });
    }
    const now = new Date().toISOString();
    await Promise.all(observations.map((item: Observation) => db.send(new PutCommand({
      TableName: table,
      Item: { userId, observationKey: `OBS#${item.startTime}#${item.id}`, ...item, receivedAt: now },
      ConditionExpression: "attribute_not_exists(userId) AND attribute_not_exists(observationKey)",
    })).catch((error: { name?: string }) => { if (error.name !== "ConditionalCheckFailedException") throw error; })));
    return json(202, { accepted: observations.length });
  }
  if (method === "GET") {
    const requested = Number(event.queryStringParameters?.limit ?? 100);
    const limit = Number.isInteger(requested) ? Math.min(200, Math.max(1, requested)) : 100;
    const result = await db.send(new QueryCommand({ TableName: table, KeyConditionExpression: "userId = :userId AND begins_with(observationKey, :prefix)", ExpressionAttributeValues: { ":userId": userId, ":prefix": "OBS#" }, ScanIndexForward: false, Limit: limit }));
    return json(200, { observations: (result.Items ?? []).map(({ userId: _u, observationKey: _k, receivedAt: _r, ...item }) => item) });
  }
  return json(405, { error: "Method not allowed" });
}
