// 只查询对方最近一次明确允许用于天气的位置，不接受查询方提供的坐标。
const MINUTE = 60_000;
const REFRESH = 30 * MINUTE;
const MAX_AGE = 3 * 60 * MINUTE;

async function forecast(lat, lon, request, now) {
  const url = new URL("https://api.open-meteo.com/v1/forecast");
  url.search = new URLSearchParams({
    latitude: lat, longitude: lon, timezone: "auto", timeformat: "unixtime",
    current: "temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m",
    hourly: "temperature_2m,weather_code,precipitation_probability,is_day", forecast_hours: 8,
  });
  const response = await request(url, { signal: AbortSignal.timeout(8000), redirect: "error" });
  if (!response.ok) throw new Error("天气服务不可用");
  const { current: c, hourly: h, timezone } = await response.json();
  if (!timezone || typeof timezone !== "string" || ![0, 1].includes(c.is_day) ||
      ![c.temperature_2m, c.apparent_temperature, c.wind_speed_10m].every(Number.isFinite) ||
      !Number.isInteger(c.relative_humidity_2m) || c.relative_humidity_2m < 0 || c.relative_humidity_2m > 100 ||
      !Number.isInteger(c.weather_code) || !Number.isSafeInteger(c.time) ||
      Math.abs(c.time * 1000 - now) > 60 * MINUTE) throw new Error("天气数据无效");
  // 时间统一为 UTC 毫秒，显示时再按目的地时区转换（包括夏令时）。
  const hours = [];
  for (const [i, time] of h.time.entries()) {
    if (!Number.isSafeInteger(time) || time * 1000 <= now) continue;
    const temp = h.temperature_2m[i], code = h.weather_code[i], rain = h.precipitation_probability[i];
    if (!Number.isFinite(temp) || !Number.isInteger(code) || ![0, 1].includes(h.is_day[i])) continue;
    hours.push({ time: time * 1000, temp, code, day: h.is_day[i] === 1, rain: Number.isInteger(rain) && rain >= 0 && rain <= 100 ? rain : null });
  }
  if (!hours.length) throw new Error("缺少小时预报");
  return {
    zone: timezone, observedAt: c.time * 1000, temp: c.temperature_2m, feels: c.apparent_temperature,
    humidity: c.relative_humidity_2m, wind: c.wind_speed_10m, code: c.weather_code, day: c.is_day === 1, hours,
  };
}

export function createWeather(request = fetch, clock = Date.now) {
  const cache = new Map();
  return async (point) => {
    if (point?.weather !== true) return { status: "missing" };
    const now = clock();
    const until = point.measuredAt + MAX_AGE;
    if (!Number.isSafeInteger(point.measuredAt) || until <= now || point.measuredAt > now + 5 * MINUTE ||
        !Number.isFinite(point.lat) || !Number.isFinite(point.lon) || Math.abs(point.lat) > 90 || Math.abs(point.lon) > 180) {
      return { status: "expired" };
    }
    const lat = point.lat.toFixed(1), lon = point.lon.toFixed(1);
    const key = `${lat},${lon}`;
    for (const [k, item] of cache) if (item.refreshAt <= now) cache.delete(k);
    let entry = cache.get(key);
    if (!entry) {
      if (cache.size >= 16) cache.delete(cache.keys().next().value);
      // 同网格并发请求共享一次查询；失败短暂退避，不记录坐标或请求 URL。
      entry = { refreshAt: now + REFRESH, pending: forecast(lat, lon, request, now) };
      cache.set(key, entry);
    }
    try {
      const report = await entry.pending;
      if (clock() >= until) return { status: "expired" };
      return { status: "ok", report, expiresAt: Math.min(until, entry.refreshAt + REFRESH),
        refreshAt: Math.min(until, entry.refreshAt) };
    } catch {
      entry.refreshAt = Math.min(entry.refreshAt, now + 5 * MINUTE);
      return { status: "unavailable", refreshAt: Math.min(until, entry.refreshAt) };
    }
  };
}
