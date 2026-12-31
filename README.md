# Boyraz Tarayıcı

Tek amacı reklamları engellemek olan tarayıcı. Philips Android/Google TV'de kumandayla ve telefonda dokunarak çalışır.

- Motor: telefonda Firefox (GeckoView) + içine gömülü **uBlock Origin** (ilk açılışta Mozilla eklenti mağazasından kendiliğinden kurulur) ve Firefox'un sıkı izleyici koruması.
- TV'de cihazın kendi motoru (WebView): Firefox TV işlemcisine ağır geliyordu. Reklamları uygulamanın kendi süzgeci (`Engel.kt`) engeller; kuralları her derlemede [uBO Lite](https://github.com/uBlockOrigin/uBOL-home) (GPL-3.0) listelerinden `araclar/kurallar.mjs` üretir. Liste her gün yeniden derlenip imzalanır (`.github/workflows/liste.yml`); TV haftada bir, yeni sürüm kurmadan kendiliğinden indirir (`Liste.kt`).
- Engellenen reklam sayacı (bugün / toplam, türlere göre).
- Arka planda video: uygulamadan çıkınca ya da ekran kapanınca ses devam eder; bildirimden duraklat/oynat.
- Sesli arama: mikrofon düğmesi (TV'de ekrandaki mikrofon düğmesi).
- TV'de fare imleci: ◀ ▶ ▲ ▼ kısa basınca küçük bir adım gider, basılı tutunca hızlanarak kayar ve bırakınca olduğu yerde durur; hiçbir düğmeye kendiliğinden gitmez. OK tıklar, kenarda sayfa kayar. Menüdeki "Kumanda" düğmesinden çerçeveli gezinmeye dönülebilir. YouTube'un TV arayüzü kendi düğme gezinmesini kullanır.

## İndirme

Her `main` güncellemesinde GitHub Actions APK'ları derleyip yeni sürüm yayınlar:

- TV: `releases/latest/download/BoyrazTarayici-TV.apk`
- Telefon: `releases/latest/download/BoyrazTarayici-Telefon.apk`
