"use client";

import { useEffect, useMemo, useState } from "react";

type Observation = { id: string; type: "heart_rate" | "sleep" | "steps"; startTime: string; endTime?: string; value: number; unit: string; source?: string };
const labels: Record<Observation["type"], string> = { heart_rate: "Heart rate", sleep: "Sleep", steps: "Steps" };

export default function Home() {
  const [url, setUrl] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [rows, setRows] = useState<Observation[]>([]);
  const [status, setStatus] = useState("Connect your deployed API to load synced readings.");
  const [busy, setBusy] = useState(false);
  const [connected, setConnected] = useState(false);

  useEffect(() => {
    setUrl(localStorage.getItem("pulse-api-url") ?? process.env.NEXT_PUBLIC_API_URL ?? "");
  }, []);

  const latest = useMemo(() => {
    const byType = new Map<string, Observation>();
    for (const row of [...rows].sort((a, b) => b.startTime.localeCompare(a.startTime))) if (!byType.has(row.type)) byType.set(row.type, row);
    return byType;
  }, [rows]);

  async function signIn() {
    setBusy(true); setStatus("Signing in through Cognito…");
    try {
      const response = await fetch("/api/auth", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ email, password }) });
      const data = await response.json() as { accessToken?: string; error?: string };
      if (!response.ok || !data.accessToken) throw new Error(data.error ?? "Sign-in failed.");
      setPassword(""); setStatus("Signed in. Loading your records…");
      const readings = await fetch(`${url.trim().replace(/\/$/, "")}/observations?limit=200`, { headers: { Authorization: `Bearer ${data.accessToken}` } });
      if (!readings.ok) throw new Error(`API returned ${readings.status}. Check that the API URL belongs to this deployment.`);
      const body = await readings.json() as { observations: Observation[] };
      setRows(body.observations); setConnected(true); setStatus(`${body.observations.length} synced readings loaded.`);
    } catch (error) { setConnected(false); setStatus(error instanceof Error ? error.message : "Sign-in failed."); }
    finally { setBusy(false); }
  }

  return <main className="shell">
    <aside className="rail"><div className="brand"><span className="brand-mark">p</span><span>pulse</span></div><div className="rail-caption">YOUR HEALTH</div><div className="nav active"><span>◫</span> Overview</div><div className="rail-note">Data is collected on your Android device and synced when the network is available.</div><div className="rail-foot"><span className="dot" /> Private by design</div></aside>
    <section className="main">
      <header className="top"><div><div className="eyebrow">PERSONAL HEALTH</div><h1>Your overview</h1></div><div className="connection"><span className="dot" /> {connected ? "Connected" : "Waiting for sync"}</div></header>
      <div className="intro"><div><h2>Latest readings</h2><p>Health Connect measurements synced from your Android phone.</p></div><div className="date-pill">◷ &nbsp; Latest available</div></div>
      <div className="cards">
        {(["heart_rate", "sleep", "steps"] as const).map((type) => { const item = latest.get(type); return <article className={`metric ${type}`} key={type}><div className="metric-top"><span>{labels[type]}</span><span className="metric-icon">{type === "heart_rate" ? "♡" : type === "sleep" ? "☾" : "↗"}</span></div><div className="metric-value">{item ? item.value.toLocaleString() : "—"}<small>{item ? ` ${item.unit}` : ""}</small></div><div className="metric-foot">{item ? new Date(item.startTime).toLocaleString() : "No synced readings yet"}</div></article>; })}
      </div>
      <div className="section-head"><div><h2>Recent readings</h2><p>Most recent records received by your backend</p></div><span className="count">{rows.length} records</span></div>
      <div className="table-wrap"><table><thead><tr><th>MEASUREMENT</th><th>VALUE</th><th>RECORDED</th><th>SOURCE</th></tr></thead><tbody>{rows.slice(0, 12).map((r) => <tr key={r.id}><td><span className={`type-dot ${r.type}`} />{labels[r.type]}</td><td className="value-cell">{r.value.toLocaleString()} {r.unit}</td><td>{new Date(r.startTime).toLocaleString()}</td><td>{r.source ?? "Health Connect"}</td></tr>)}{!rows.length && <tr><td className="empty" colSpan={4}>Connect your API and sync the Android collector to see health readings here.</td></tr>}</tbody></table></div>
      <section className="connect"><div className="connect-title"><div className="sync-icon">↻</div><div><h2>Backend connection</h2><p>Sign in to your Cognito account to load readings from your API.</p></div></div><div className="form auth-form"><label>API URL<input value={url} onChange={(e) => setUrl(e.target.value)} placeholder="https://api.example.com" /></label><label>Email<input value={email} onChange={(e) => setEmail(e.target.value)} type="email" autoComplete="username" /></label><label>Password<input value={password} onChange={(e) => setPassword(e.target.value)} type="password" autoComplete="current-password" /></label><button onClick={signIn} disabled={busy || !url || !email || !password}>{busy ? "Connecting…" : "Sign in"}</button></div><div className="status" role="status">{status}</div></section>
      <footer>Pulse stores synced records in your own backend. The dashboard does not measure health data.</footer>
    </section>
  </main>;
}
