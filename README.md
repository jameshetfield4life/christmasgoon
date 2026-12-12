# Christmas Party (Fabric 1.20.1) - Build 1

Durum: KAYNAK KOD HAZIR, DERLENMEDI/TEST EDILMEDI (uretim ortaminda Fabric/Mojang maven erisimi engelliydi).

## Derleme (yerel makine, JDK 17+ gerekir)
    gradle wrapper --gradle-version 8.8    # Gradle kuruluysa; ya da IntelliJ ile projeyi ac
    ./gradlew build
JAR: build/libs/christmas-party-0.1.0-build1.jar  (-sources.jar'i kullanma)

## Kurulum
1. Minecraft 1.20.1 + Fabric Loader >= 0.15 + Fabric API 0.92.2+1.20.1
2. JAR'i hem sunucunun hem her oyuncunun mods klasorune koy.
3. Tek oyunculu dunyada "LAN'a Ac" ile veya dedicated server ile baslat.

## Komutlar
/xmas start | stop | status | lobby   (izin seviyesi gerekmez)

## Build 1 ozellikleri
- Maks 8 oyuncu (9. oyuncu kicklenir), kod ile uretilen Noel lobisi (0,220,0)
- State machine: LOBBY > COUNTDOWN > RUNNING > ENDING > LOBBY
- Server-client paketi (christmasparty:state) + HUD, boss bar, title geri sayimi
- Disconnect: oyuncu < 2 olursa geri sayim iptal / round biter
- Round build 1'de sadece altyapi testidir (minigame yok)

## Bilinen sorunlar
- Henuz hic derlenmedi; derleme hatalari cikabilir (Yarn/Loom surumleri dogrulanmadi)
- Simple Voice Chat: Build 1'de ozel entegrasyon yok, sadece engellenmiyor (suggests)
