# SpeedCam 10.18 – separat källkodstest
Bygger på den uppladdade v8-kamerakällkoden, inte den kompilerade v10.17. Testpaketet har eget applicationId så att det kan installeras bredvid den riktiga appen efter ett lyckat bygge. Ersätter inte v10.17. Karta, G-mätare och inbrända senare overlays saknas i denna bas.

Inställningsknappen låter användaren välja Av/Låg/Medel/Hög. Valet läses vid inspelningsstart. Varje lyckad front- eller bakvideo köas för analys och Media3-export. Originalen sparas alltid. Ljudspåret tas inte uttryckligen bort. Export sker i appens process och kan avbrytas om Android dödar processen. Ingen ändring av preview eller kamerans stabilisering. Rörelseanalysen är translation-only med upp till 30 sampel/s (begärda bildrutor, faktiskt antal beror på videons bildfrekvens och avkodaren), inte full vibrations- eller rolling-shutter-korrigering. Ny videofil publiceras först efter lyckad export. Koden är inte kompilerad eller provkörd här.

Bygg i en separat GitHub-repo eller lokal Android Studio med SDK 35 och JDK 17. Med bifogat Actions-flöde kan en debug-APK byggas. Testa först korta klipp i alla lägen, ljud, stående/liggande, dubbelkamera och felhantering. För v10.17-produktionsintegrering behövs dess riktiga källkod och effekten måste ligga före overlay-kompositionen.

Uppdatering: triangulärt viktad utjämning av rörelsebanan, med cirka 0,27/0,53/0,87 sekunders halvfönster. Mer beräkning efter inspelningen. Ingen kompilerings- eller enhetsverifiering.
