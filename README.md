# Christmas Party (Fabric 1.20.1) - Build 4

Durum: GitHub Actions'ta derleniyor; oyunda test kullanici tarafindan yapiliyor.

## Derleme (yerel makine, JDK 17+ gerekir)
    gradle wrapper --gradle-version 8.8    # Gradle kuruluysa; ya da IntelliJ ile projeyi ac
    ./gradlew build
JAR: build/libs/christmas-party-0.3.0-build3.jar  (-sources.jar'i kullanma)

## Kurulum
1. Minecraft 1.20.1 + Fabric Loader >= 0.15 + Fabric API 0.92.2+1.20.1
2. JAR'i sunucunun VE her oyuncunun mods klasorune koy (mod zorunlu; modsuz/farkli surumlu istemci girişte reddedilir).
3. Tek oyunculu dunyada "LAN'a Ac" ile veya dedicated server ile baslat.

## Komutlar
/xmas start | start force | stop | status | join | leave | lobby   (izin seviyesi gerekmez)
Op: /xmas dragon (ejderha durumu), /xmas dragonyaw [derece] (ejderha yönünü canlı ayarla), /xmas music sync

## Build 1 ozellikleri
- Maks 8 oyuncu (9. oyuncu kicklenir), kod ile uretilen Noel lobisi (0,220,0)
- State machine: LOBBY > COUNTDOWN > RUNNING > ENDING > LOBBY
- Server-client paketi (christmasparty:state) + HUD, boss bar, title geri sayimi
- Disconnect: oyuncu < 2 olursa geri sayim iptal / round biter
- Round build 1'de sadece altyapi testidir (minigame yok)

## Bilinen sorunlar
- Henuz hic derlenmedi; derleme hatalari cikabilir (Yarn/Loom surumleri dogrulanmadi)
- Simple Voice Chat: Build 1'de ozel entegrasyon yok, sadece engellenmiyor (suggests)

## Oynanis (Build 2)
- `/xmas start`: seri baslar. Her tur: sonraki oyun duyurulur -> 12 sn geri sayim -> round -> sonuc ekrani (10 sn)
  -> lobi -> uygun oyuncu varsa otomatik yeni oyun. `/xmas stop` seriyi bitirir.
- `/xmas leave` / `join`: sonraki oyunlari izleyici olarak atla / geri katil. Gec baglanan geri sayimda dahil olur.
- Rastgele secim: 3 oyun var (Snowball Fight, Christmas Spleef, Santa's Parkour). Tum oyunlar bir kez oynanmadan
  havuz tekrar etmez, ayni oyun ust uste gelmez.
- Snowball Fight: kartopu sag tik; her vurus vurulanin itilme gucunu arttirir; dusen/arena disina cikan elenir
  (izleyici olur); arena 35. saniyeden sonra daralir; son kalan kazanir; sure 150 sn. Puan: 1.=5, 2.=3, 3.=2, digerleri 1.
- Dunyada ilk acilista lobi (0,220,0) ve arena (96,200,0) uretilir. Mod tum oyunculari lobiye alir ve envanterlerini
  temizler: ayri bir "party dunyasi" kullan.
- Kaldirma: modu cikar, `/gamemode survival` ile oyun modunu duzelt, gerekirse `/gamerule doDaylightCycle true`.

## Oyunlar
- **Snowball Fight** (arena (96,200,0), yaricap 20): kartopu itmesi sunucuda hesaplanir; ilk vurus ~2.5 blok, vurus
  sayisi arttikca guc artar. Arena 30. saniyeden sonra daralir. 150 sn.
- **Christmas Spleef** (arena (200,200,0)): iki katman kar, etrafi yuksek duvarli "kar kuresi". Macera modunda
  yalnizca kar kirilabilen demir kurek (Efficiency V, CanDestroy). Kartopu ile hafif itme. 45. saniyeden sonra zemin
  cokmeye baslar. Alt katmandan da dusen elenir. 120 sn. Bloklar dusmez (doTileDrops kapatilir).
- **Santa's Parkour** (baslangic (300,200,0), +x yonunde ~235 blok): Koy meydani -> catilar -> dev agaclar -> buz
  magarasi -> kuzey isiklari -> Santa'nin atolyesi. 3 checkpoint; dusersen son checkpoint'e doner. Oyuncular birbirine
  carpmaz. Ilk bitirenden sonra 40 sn. Sureler `config/christmasparty/parkour_records.txt` dosyasinda kalicidir.
- **Christmas Hide & Seek** (arena (100,200,400), 61x61 Noel köyü): düz saklambaç (prop hunt YOK). Arayıcılar meydanda
  gözü bağlı ve hareketsiz bekler, saklananlar 30 sn'de dağılır. Arayıcının vurduğu saklanan yakalanır ve arayıcı olur.
  Herkes yakalanınca ya da 240 sn dolunca biter. 90/140/175/195. saniyelerde saklananlar 3 sn parlar. Puan: saklanan
  = ne kadar uzun yakalanmadığı (+ yakaladıkları), arayıcı = yakalama oranı. 2-8 oyuncu (6+ oyuncuda 2 arayıcı).
  Tek kişiyle `/xmas start force` ile gelirsen arayıcı olmaz; haritayı gezebilirsin. İsim etiketleri gizlidir.

## B menüsü (istemci)
**B** tuşu Christmas Party menüsünü açar (oyunu duraklatmaz; kontroller Seçenekler > Kontroller'den değişir):
müzik sesi kaydırıcısı, müzik aç/kapat, oyun paneli ve "çalan şarkı" satırını gizle/göster. Ayarlar
`config/christmasparty-client.properties` dosyasında saklanır (`/xmusic` komutları aynı ayarı kullanır).

## Müzik sistemi (0.3.1)
Sunucu ilk açılışta `config/christmasparty/music/` klasörünü oluşturur. İçine `.mp3` veya `.ogg` (Vorbis) at; sunucu
~20 sn'de bir tarar (veya `/xmas music reload`). Şarkılar sırayla, **herkes aynı saniyede** duyacak şekilde çalar.
Süre yalnızca sunucuda oyuncu varken ilerler. Dosya başına en fazla 30 MB; Opus-OGG ve diğer biçimler atlanır
(`/xmas music list` atlananları gösterir).

- Herkes: `/xmas music now`, `/xmas music list`
- Op (izin seviyesi 2) veya LAN ev sahibi: `skip`, `previous`, `pause`, `resume`, `stop`, `play <no veya isim>`,
  `repeat off|one|all` (varsayılan: all), `shuffle on|off`, `reload`
- Oyuncu başına (istemci): `/xmusic volume 0-100`, `/xmusic mute`, `/xmusic unmute`, `/xmusic info`.
  Ses = senin seviyen x Minecraft ANA ses. Vanilla müziği susturmak için oyun ayarlarında "Müzik" kaydırmasını 0 yap.
- **Toplu indirme (0.4.0):** op `/xmas music sync` yazınca müzik durur, sunucu TÜM şarkıları herkese yollar; herkes hepsini
  indirince müzik otomatik ilk şarkıdan başlar (`/xmas music sync cancel` iptal eder). İlerleme HUD'da ve B menüsünde
  görünür. Senkron dışında da sunucu, çalan şarkıdan sonra sıradaki tüm şarkıları arka planda indirtir (artık yalnızca
  bir sonrakini değil). İstemci önbelleği ~384 MB; toplam şarkı boyutu bundan büyükse senkron uyarı verir.
- Nasıl çalışır: sunucu dosyayı oyunculara parça parça yollar (bant genişliği sınırlı, çalan şarkı öncelikli, sıradaki
  şarkı arka planda önceden iner). İstemci şarkı **tamamen inince** sunucunun zaman çizelgesindeki konumdan başlar;
  geç katılan biri şarkı inene kadar sessiz kalır (HUD'da "indiriliyor %" yazar).

## Changelog
### 0.4.0-build4
- Düzeltme: lobiye dönüş / oyuna girişte 2 sn "aşağı düşme" - ışınlanan oyuncular ~2.5 sn havada sabit tutulur
  (istemci haritayı yüklerken boşluğa düşmesin); round başı oyun da bu sürede duraklar, "BAŞLA!" sonra gelir.
- Düzeltme: Parkour'da ejderhanın yıktığı yerler artık tur bitince tamamen yeniden kurulur (sonraki turlar temiz).
- Parkour ejderhası: faz hedefi sabitlendi (yön kayması), spawn doğrulaması + yeniden deneme, hata ayıklama
  komutları `/xmas dragon`, `/xmas dragonyaw`. Yön oyunda test edilmedi; yanlışsa `/xmas dragonyaw 0|90|180|270`.
- Yeni: B menüsü (müzik sesi, sessiz, panel gizleme).
- Yeni: `/xmas music sync` toplu müzik indirme + arka planda tüm şarkıları indirme. Protokol 5.
- Yeni oyun: Christmas Hide & Seek.
- Santa's Workshop Heist bu build'de YOK: kuralları orijinal spec'te yazıyor, spec elimde değildi.

### 0.3.1-build3
- Spleef: kar artık duvara kadar uzanıyor (kenar boşluğu düzeltildi), 3 katman, daha hızlı çökme.
- Parkour: 60 platform / ~340 blok, 1x1 direkler, kaygan buz, 4 bloklu atlayışlar, 4 checkpoint; kartopuyla itme;
  arkadan kovalayan Ender Dragon (hızı en geri oyuncuya göre ayarlanır, geçtiği yeri yıkar, önüne düşen yenilir).
- Müzik sistemi (sunucu klasöründen herkese stream, op kontrolleri, istemci ses ayarı). Protokol 4.

### 0.3.0-build3
- Snowball Fight: arena buyutuldu (yaricap 14 -> 20, 12 siper, 4 cukur); kartopu itmesi duzeltildi (vanilla
  kartopu oyuncuya 0 hasar verdigi icin hasar kancasi calismiyordu; artik sunucu kartopunun yolunu tarar).
- Yeni: Christmas Spleef, Santa's Parkour (checkpoint, yaris, kalici bitis sureleri, carpismasiz takim).
- Sonuc ekraninda oyuncu basina detay (kill / sure). Protokol 3.
### 0.2.0-build2
- Round sistemi, otomatik seri, sonuc ekrani, oturum puan tablosu, join/leave, rastgele secici (yerelde test edildi).
- Snowball Fight + kendi arenasi (yuzen Noel platformu, 4 ucurum cukuru, hediye siperleri, daralan arena).
- Mod zorunlu: login el sikismasi (modsuz veya farkli protokol reddedilir).
- HUD'da canli skor tablosu.
### 0.1.1-build1
- Lobi buyutuldu (yaricap 13 -> 22): 4 ev (somine, ic dekor, camli pencereler), 4 kardan adam, 8 mini cam agaci,
  seker bastonu lambalar, isikli cakil yollar. Eski lobi dunyada varsa ilk acilista otomatik yeniden uretilir.
- Lobi surekli gece: dunya zamani geceye sabitlenir, `doDaylightCycle` ve `doMobSpawning` kapatilir
  (geri acmak icin `/gamerule doDaylightCycle true`; mod yine de geceye ceker, tamamen kaldirmak icin modu cikar).
- `/xmas start force`: tek basina test icin 2 oyuncu sartini atlar (normal `/xmas start` hala 2 oyuncu ister).
