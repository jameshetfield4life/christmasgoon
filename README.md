# Christmas Party (Fabric 1.20.1) - Build 2

Durum: GitHub Actions'ta derleniyor; oyunda test kullanici tarafindan yapiliyor.

## Derleme (yerel makine, JDK 17+ gerekir)
    gradle wrapper --gradle-version 8.8    # Gradle kuruluysa; ya da IntelliJ ile projeyi ac
    ./gradlew build
JAR: build/libs/christmas-party-0.2.0-build2.jar  (-sources.jar'i kullanma)

## Kurulum
1. Minecraft 1.20.1 + Fabric Loader >= 0.15 + Fabric API 0.92.2+1.20.1
2. JAR'i sunucunun VE her oyuncunun mods klasorune koy (mod zorunlu; modsuz/farkli surumlu istemci girişte reddedilir).
3. Tek oyunculu dunyada "LAN'a Ac" ile veya dedicated server ile baslat.

## Komutlar
/xmas start | start force | stop | status | join | leave | lobby   (izin seviyesi gerekmez)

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
- Rastgele secim: tum oyunlar bir kez oynanmadan havuz tekrar etmez, ayni oyun ust uste gelmez.
  Build 2'de tek oyun var (Snowball Fight), bu yuzden tekrar kacinilmaz; Build 3'te ikinci oyun gelince devreye girer.
- Snowball Fight: kartopu sag tik; her vurus vurulanin itilme gucunu arttirir; dusen/arena disina cikan elenir
  (izleyici olur); arena 35. saniyeden sonra daralir; son kalan kazanir; sure 150 sn. Puan: 1.=5, 2.=3, 3.=2, digerleri 1.
- Dunyada ilk acilista lobi (0,220,0) ve arena (96,200,0) uretilir. Mod tum oyunculari lobiye alir ve envanterlerini
  temizler: ayri bir "party dunyasi" kullan.
- Kaldirma: modu cikar, `/gamemode survival` ile oyun modunu duzelt, gerekirse `/gamerule doDaylightCycle true`.

## Changelog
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
