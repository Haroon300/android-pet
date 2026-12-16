# Desktop Pet Bot - Android (phone + tablet)

## APK banane ke 2 aasan tareeqe

### A) GitHub Actions (PC par kuch install nahi)
1. github.com par free account, naya repository banao.
2. Is folder ki saari files upload karo (".github" folder samet).
3. Repository > Actions > "Build APK" > Run workflow. 3-5 minute baad Artifacts se `DesktopPetBot-APK` download karo.
4. Zip khol kar `app-debug.apk` phone mein bhejo aur install karo ("Unknown sources" allow karna hoga).

### B) Android Studio
File > Open > is folder ko kholo > Build > Build APK(s).
APK: app/build/outputs/apk/debug/app-debug.apk

## Phone par setup (app kholo, 4 buttons)
1. Overlay permission (zaroori)
2. Accessibility on (icons aur text boxes ki jagah janne ke liye; sirf position, text read/save nahi hota)
3. Notifications allow
4. Battery: Unrestricted
Phir "Pet chalu karo".

## Controls
Tap = reaction | double tap = bara jump | pakar kar kheencho/phenko = throw | long press = settings
