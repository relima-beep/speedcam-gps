# SpeedCam – återställningspaket (förberedelse för v10.19)

Det här är inte en ny APK eller ett färdigt Android Studio-projekt. Original-APK:erna v10.10 och v10.15 är oförändrade. Ändringsarkiven är tidigare sparade filer. v10.18-arkivet är endast referens för stabiliseringskoden och ska INTE ersätta originalets gränssnitt.

## Återställ kod på GitHub
1. Skapa ett nytt privat repo, exempelvis speedcam-recovery. Använd inte befintliga speedcam-gps.
2. Packa upp detta arkiv och ladda upp original/, andringar/, README.md och .github/workflows/recover.yml till repots rot. Den dolda mappen .github måste följa med; skapa annars filen med exakt sökväg via Add file > Create new file.
3. Öppna Actions > Recover SpeedCam source > Run workflow.
4. Om körningen lyckas, hämta artefakten SpeedCam-recovered-source. Den innehåller apktool-avkodade resurser och Smali samt JADX:s Java-rekonstruktion. JADX kan ge ofullständiga metoder; Smali är den mer trogna representationen.
5. Ladda upp artefaktens zip i chatten för vidare analys. Installera inte om någon APK i detta steg.

## Vidare ändringar
Jämför v10.15 med v10.10 för att bevara NordicFrame, NordicStyle och inställningsdialogen. Undersök MapPainter, MiniMapView och RecordedMapOverlay; vägdata kommer från en extern Overpass-tjänst och kan saknas av nätverks- eller cacheorsaker. Integrera valbar stabilisering i videoexporten före HUD-kompositionen, inte i preview. Spara alltid originalvideo och testa ljud, dubbelkamera och kartan.

## Status
APK-filerna har inspekterats lokalt: klassdefinitioner för ram, karta, export och galleri finns i båda; separata G-mätar-, maxhastighets- och vindfilterklasser finns i v10.15. Apktool/JADX och Android SDK saknas i den aktuella miljön och nätverksåtkomst från byggmiljön saknas. Därför är arbetsflödet inte provkört och ingen ny APK har skapats. Inga ändringar på befintligt GitHub-repo.
