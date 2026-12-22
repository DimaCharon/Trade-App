package com.tradequest.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class MarketData {
    private MarketData() {}

    static final class Candle {
        final long time;
        final double open, high, low, close, volume;
        Candle(long time, double open, double high, double low, double close, double volume) {
            this.time=time; this.open=open; this.high=high; this.low=low; this.close=close; this.volume=volume;
        }
    }

    static java.io.File cacheDir;
    static volatile String source = "Bybit";
    private static final String[] HOSTS = {"https://api.bybit.com", "https://api.bytick.com", "https://data-api.binance.vision"};
    private static volatile int host = 0;
    private static final java.util.Map<String, Object[]> MEMORY = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ExecutorService NET = java.util.concurrent.Executors.newFixedThreadPool(4);

    static List<Candle> load(String symbol, String interval) throws Exception { return cached(symbol, interval, 2, 100); }

    // Минутная история для бинарного режима (экспирация до 24 часов).
    static List<Candle> loadBinaryHistory(String symbol) throws Exception { return cached(symbol, "1", 4, 3000); }

    /** Память (5 минут) -> сеть по очереди с трёх адресов -> копия на диске. */
    @SuppressWarnings("unchecked")
    private static List<Candle> cached(String symbol, String interval, int pages, int min) throws Exception {
        validateRequest(symbol, interval);
        String key = symbol + "_" + interval + "_" + pages;
        Object[] hit = MEMORY.get(key);
        if (hit != null && System.currentTimeMillis() - (Long) hit[0] < 300000L) { source = (String) hit[2]; return (List<Candle>) hit[1]; }
        Exception last = null;
        int first = host;
        for (int i = 0; i < HOSTS.length; i++) {
            int h = (first + i) % HOSTS.length;
            try {
                List<Candle> data = loadPages(HOSTS[h], symbol, interval, pages);
                removeUnclosed(data, intervalMillis(interval));
                if (data.size() < min) throw new Exception("Мало свечей: " + data.size());
                host = h;
                source = h == 2 ? "Binance (спот)" : "Bybit";
                MEMORY.put(key, new Object[]{System.currentTimeMillis(), data, source});
                save(key, data);
                return data;
            } catch (Exception e) { last = e; }
        }
        List<Candle> old = restore(key);
        if (old.size() >= min) { source = "сохранённая копия"; return old; }
        throw last;
    }

    private static void save(String key, List<Candle> data) {
        if (cacheDir == null) return;
        try (java.io.PrintWriter out = new java.io.PrintWriter(new java.io.File(cacheDir, key))) {
            for (Candle c : data) out.println(c.time + "," + c.open + "," + c.high + "," + c.low + "," + c.close + "," + c.volume);
        } catch (Exception ignored) { }
    }

    private static List<Candle> restore(String key) {
        List<Candle> data = new ArrayList<>();
        if (cacheDir == null) return data;
        try (BufferedReader in = new BufferedReader(new java.io.FileReader(new java.io.File(cacheDir, key)))) {
            String line;
            while ((line = in.readLine()) != null) {
                String[] v = line.split(",");
                data.add(new Candle(Long.parseLong(v[0]), Double.parseDouble(v[1]), Double.parseDouble(v[2]), Double.parseDouble(v[3]), Double.parseDouble(v[4]), Double.parseDouble(v[5])));
            }
        } catch (Exception ignored) { data.clear(); }
        return data;
    }

    /** Страницы грузятся параллельно: конец каждой вычисляется заранее. */
    private static List<Candle> loadPages(String base, String symbol, String interval, int pages) throws Exception {
        long span = intervalMillis(interval) * 1000L, now = System.currentTimeMillis();
        List<java.util.concurrent.Future<List<Candle>>> jobs = new ArrayList<>();
        for (int i = 0; i < pages; i++) {
            final Long end = i == 0 ? null : now - span * i;
            jobs.add(NET.submit(() -> {
                try { return loadPage(base, symbol, interval, end, 1000); }
                catch (java.io.IOException e) { return loadPage(base, symbol, interval, end, 1000); }
            }));
        }
        java.util.TreeMap<Long, Candle> all = new java.util.TreeMap<>();
        for (java.util.concurrent.Future<List<Candle>> job : jobs)
            for (Candle c : job.get()) all.put(c.time, c);
        return new ArrayList<>(all.values());
    }

    private static void validateRequest(String symbol,String interval) {
        if(symbol==null||!symbol.matches("[A-Z0-9]{2,20}"))throw new IllegalArgumentException("Некорректный торговый инструмент");
        if(interval==null||!interval.matches("1|3|5|15|30|60|120|240|360|720|D|W|M"))throw new IllegalArgumentException("Некорректный таймфрейм");
    }

    static boolean isValidCandle(Candle c) {
        return c!=null&&c.time>0&&Double.isFinite(c.open)&&Double.isFinite(c.high)
                &&Double.isFinite(c.low)&&Double.isFinite(c.close)&&Double.isFinite(c.volume)
                &&c.open>0&&c.high>0&&c.low>0&&c.close>0&&c.volume>=0
                &&c.high>=Math.max(c.open,c.close)&&c.low<=Math.min(c.open,c.close)&&c.high>=c.low;
    }

    private static long intervalMillis(String interval) {
        if("D".equals(interval))return 86400000L;
        if("W".equals(interval))return 604800000L;
        if("M".equals(interval))return 2592000000L;
        return Long.parseLong(interval)*60000L;
    }

    private static void removeUnclosed(List<Candle> data,long duration) {
        long now=System.currentTimeMillis();
        while(!data.isEmpty() && data.get(data.size()-1).time+duration>now)data.remove(data.size()-1);
    }

    private static List<Candle> loadPage(String base,String symbol,String interval,Long end,int limit) throws Exception {
        boolean binance=base.contains("binance");
        String category="XAUTUSDT".equals(symbol)?"spot":"linear";
        String tf=interval.equals("D")?"1d":interval.equals("W")?"1w":interval.equals("M")?"1M":Integer.parseInt(interval)<60?interval+"m":(Integer.parseInt(interval)/60)+"h";
        String query=binance
                ?base+"/api/v3/klines?symbol="+symbol+"&interval="+tf+"&limit="+limit+(end==null?"":"&endTime="+end)
                :base+"/v5/market/kline?category="+category+"&symbol="+symbol+"&interval="+interval+"&limit="+limit+(end==null?"":"&end="+end);
        HttpURLConnection connection=(HttpURLConnection)new URL(query).openConnection();
        connection.setRequestMethod("GET");connection.setConnectTimeout(5000);connection.setReadTimeout(9000);
        connection.setUseCaches(false);connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept","application/json");connection.setRequestProperty("User-Agent","TradeQuest-Android/2.0");
        try {
            int code=connection.getResponseCode();
            InputStream stream=code>=200&&code<300?connection.getInputStream():connection.getErrorStream();
            if(stream==null)throw new Exception("Пустой ответ Bybit (HTTP "+code+")");
            StringBuilder body=new StringBuilder();
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))){
                String line;while((line=reader.readLine())!=null){body.append(line);if(body.length()>2_000_000)throw new Exception("Ответ API превышает допустимый размер");}
            }
            if(code<200||code>=300)throw new Exception("Bybit HTTP "+code);
            JSONArray rows;
            if(binance){rows=new JSONArray(body.toString());}
            else{
                JSONObject root=new JSONObject(body.toString());
                if(root.optInt("retCode",-1)!=0)throw new Exception(root.optString("retMsg","Ошибка ответа биржи"));
                rows=root.getJSONObject("result").getJSONArray("list");
            }
            List<Candle> candles=new ArrayList<>();
            for(int i=0;i<rows.length();i++){
                JSONArray row=rows.getJSONArray(i);
                try {
                    Candle candle=new Candle(Long.parseLong(row.getString(0)),Double.parseDouble(row.getString(1)),
                            Double.parseDouble(row.getString(2)),Double.parseDouble(row.getString(3)),
                            Double.parseDouble(row.getString(4)),Double.parseDouble(row.getString(5)));
                    if(isValidCandle(candle))candles.add(candle);
                } catch(RuntimeException ignored) { /* Skip malformed provider rows. */ }
            }
            Collections.sort(candles,(a,b)->Long.compare(a.time,b.time));
            return candles;
        } catch(java.io.IOException e) { connection.disconnect(); throw e; }
    }
}
