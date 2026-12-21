import { test } from "node:test";
import assert from "node:assert/strict";
import { createWeather } from "../src/weather.js";

const now = Date.UTC(2026, 11, 20, 15);
const point = { weather: true, lat: 31.23456, lon: 121.49876, measuredAt: now };
function sample(at) {
  return {
    timezone: "Asia/Shanghai",
    current: { time: at / 1000, temperature_2m: 12.5, relative_humidity_2m: 60, apparent_temperature: 10,
      wind_speed_10m: 2, is_day: 0, weather_code: 2 },
    hourly: { time: [at / 1000, at / 1000 + 3600], weather_code: [2, 61], temperature_2m: [12, 13],
      is_day: [0, 0], precipitation_probability: [null, 65] },
  };
}

test("旧位置、无授权、过期及异常时间均不查询第三方", async () => {
  let calls = 0;
  const weather = createWeather(() => { calls++; }, () => now);
  for (const input of [null, {}, { ...point, weather: false }, { ...point, weather: "true" }]) {
    assert.equal((await weather(input)).status, "missing");
  }
  for (const measuredAt of [now - 3 * 3600000, now + 3600000, NaN]) {
    assert.equal((await weather({ ...point, measuredAt })).status, "expired");
  }
  assert.equal(calls, 0);
});

test("同网格合并并发查询，30 分钟刷新，快照有效期不被缓存延长", async () => {
  let time = now;
  const urls = [];
  const weather = createWeather(async url => {
    urls.push(url);
    return Response.json(sample(time));
  }, () => time);
  const older = { ...point, lat: 31.22, measuredAt: now - 179 * 60000 };
  const [result, other] = await Promise.all([weather(point), weather(older)]);
  assert.equal(urls.length, 1);
  assert.equal(urls[0].searchParams.get("latitude"), "31.2");
  assert.equal(urls[0].searchParams.get("longitude"), "121.5");
  assert.equal(result.report.zone, "Asia/Shanghai");
  assert.equal(result.report.day, false);
  assert.deepEqual(result.report.hours, [{ time: now + 3600000, temp: 13, code: 61, day: false, rain: 65 }]);
  assert.equal(other.expiresAt, now + 60000);
  time += 29 * 60000;
  assert.equal((await weather(older)).status, "expired");
  await weather(point);
  assert.equal(urls.length, 1);
  time += 60000;
  await weather(point);
  await weather({ ...point, lon: -74.05 });
  assert.equal(urls.length, 3);
});

test("超时、空数据和非成功状态隐藏天气，5 分钟后可恢复", async () => {
  let time = now, calls = 0;
  const weather = createWeather(async () => {
    calls++;
    if (calls === 1) throw new Error("timeout");
    if (calls === 2) return Response.json({ current: null });
    if (calls === 3) return new Response(null, { status: 503 });
    return Response.json(sample(time));
  }, () => time);
  for (let i = 1; i <= 3; i++) {
    assert.equal((await weather(point)).status, "unavailable");
    assert.equal((await weather(point)).status, "unavailable");
    assert.equal(calls, i);
    time += 5 * 60000;
  }
  assert.equal((await weather(point)).status, "ok");
});
