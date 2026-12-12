# Chaînes Enfant — lecteur YouTube verrouillé pour Android TV

L'application affiche une grille de vidéos façon YouTube, uniquement avec les chaînes (ou playlists) que vous avez choisies.
Haut/bas/gauche/droite pour naviguer (onglets en haut = une chaîne chacun), OK pour lire,
OK = pause, gauche/droite = ±10 s, Retour = revenir à la grille.
Pas de recherche, pas de recommandations, pas de sortie vers YouTube : le retour ne quitte pas l'application.
Chaînes par défaut : Dawood Kids TV, زاد الحروف, سكر و نونا (modifiables dans le mode parent).
Les vidéos viennent des flux RSS publics des chaînes (les 15 plus récentes de chacune).

## Compiler l'APK

### Option A — GitHub (sans rien installer)
1. Créez un dépôt GitHub privé et envoyez-y tout ce dossier (y compris `.github`).
2. Onglet **Actions** → **Build APK** → **Run workflow**.
3. À la fin, téléchargez l'artefact **ChaineEnfant-apk** (il contient `app-debug.apk`).

### Option B — Android Studio
Ouvrir le dossier → *Build > Build Bundle(s) / APK(s) > Build APK(s)*.
Fichier : `app/build/outputs/apk/debug/app-debug.apk`.

## Installer sur la télé
Application « Downloader » sur Android TV (avec un lien vers l'APK), ou une clé USB, ou `adb install app-debug.apk`.
Autorisez « sources inconnues » pour l'application qui ouvre le fichier.

## Premier lancement
1. L'application demande de créer un **code secret** : 6 à 8 touches (haut/bas/gauche/droite/OK/chiffres), à répéter une fois.
2. Dans la lecture, tapez ce code (moins de 4 s entre deux touches) : le **mode parent** s'ouvre.
   Il affiche une adresse (`http://192.168.x.x:8080`) et un code à 4 chiffres.
3. Sur votre téléphone (même Wi-Fi), ouvrez l'adresse, saisissez le code, puis une chaîne par ligne :
   `Nom | @identifiant` (lien YouTube, `UC…` ou playlist `PL…` acceptés).
4. Fermez le mode parent : la lecture démarre.

## Sur téléphone
Même APK. Navigation au doigt : onglets en haut, toucher une vidéo pour la lire, toucher l'écran pour afficher les commandes (⬅ ⏪ ⏯ ⏩ ⏭).
Le cadenas 🔒 en haut à droite ouvre un clavier pour taper le code secret ; dans le mode parent, « Modifier les chaînes ici » permet de saisir les chaînes sans autre appareil.

## Mode lanceur (recommandé)
Dans le mode parent, activez « Mode lanceur », puis appuyez sur Accueil et choisissez cette application
avec « Toujours ». La touche Accueil ramène alors dans l'application.
Pour revenir à la normale : code secret → « Réglages Android TV » ou désactiver le mode lanceur.

## Limites
- Les vidéos dont le propriétaire a interdit l'intégration sont sautées automatiquement.
- Sans appareil protégé (profil restreint, Family Link), un enfant peut débrancher/éteindre la télé : ce n'est pas bloquable par une application.
