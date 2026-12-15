# Boyraz Tarayıcı

Tek amacı reklamları engellemek olan tarayıcı. Philips Android/Google TV'de kumandayla ve telefonda dokunarak çalışır.

- Motor: Firefox (GeckoView) + içine gömülü **uBlock Origin** (ilk açılışta Mozilla eklenti mağazasından kendiliğinden kurulur), ayrıca Firefox'un sıkı izleyici koruması.
- Engellenen reklam sayacı (bugün / toplam, türlere göre).
- Arka planda video: uygulamadan çıkınca ya da ekran kapanınca ses devam eder; bildirimden duraklat/oynat.
- Sesli arama: mikrofon düğmesi (TV'de ekrandaki mikrofon düğmesi).
- TV'de ekranda gezen imleç: ◀ ▶ ▲ ▼ ile gez, OK ile tıkla, sayfanın kenarında kaydırır; Kanal +/- sayfa kaydırır.

## İndirme

Her `main` güncellemesinde GitHub Actions APK'ları derleyip yeni sürüm yayınlar:

- TV: `releases/latest/download/BoyrazTarayici-TV.apk`
- Telefon: `releases/latest/download/BoyrazTarayici-Telefon.apk`
