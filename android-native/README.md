# Opuscule Android natif

Client Android ciblé, écrit en Kotlin avec Jetpack Compose. Il n'utilise ni Expo,
ni React Native, ni WebView. Il se connecte au backend Railway existant avec les
routes mobiles et conserve le jeton de session chiffré par Android Keystore.

## Ce que contient la V1 finale

- `Accueil` : bienvenue Opuscule, accès directs, capture rapide et réglages.
- `Fichiers` : arbre et recherche, notes Markdown lisibles et modifiables,
  création rapide, dossiers chiffrés et lecteurs adaptés à tous les formats
  Opuscule.
- `Réviser` : volume de 1 à 50 questions choisi avant le lancement, série globale
  ou sélection limitée aux quiz et définitions réellement exploitables; tirage
  pondéré, source, édition et suppression d'une question, correction et bilan.
  La liste reste disponible avec un serveur plus ancien grâce à une détection
  locale des fichiers JSON révisables.
- `Organiser` : idées, citations, fact checks, tâches, agenda, habitudes, vie en
  semaines ou mois et statistiques d'utilisation.
- `Articles` : fil publié, lecture, réactions, commentaires et réponses, partage
  public, suppression de ses propres articles et commentaires.
- Thème noir, clair ou système, navigation à cinq racines, détails immersifs, icônes
  cohérentes et jeton de session chiffré par Android Keystore.

## Ouvrir le projet

1. Installer Android Studio.
2. Dans le premier assistant, installer `Android SDK Platform 35`,
   `Android SDK Build-Tools` et `Android SDK Platform-Tools`.
3. Ouvrir le dossier `android-native` dans Android Studio.
4. Attendre la synchronisation Gradle, puis lancer `app` sur un téléphone ou un
   émulateur.

Le serveur utilisé est défini par `API_BASE_URL` dans `app/build.gradle.kts`.
La valeur par défaut pointe vers le backend Railway de production.

## Générer l'APK

Dans PowerShell, depuis ce dossier :

```powershell
powershell -ExecutionPolicy Bypass -File .\build-debug.ps1
```

L'APK est généré ici et copié pour le téléchargement depuis le site :

```text
app\build\outputs\apk\debug\app-debug.apk
..\server\downloads\opuscule-android.apk
```

## Installer sur un téléphone USB

Sur le téléphone, activer `Options pour les développeurs` puis `Débogage USB`,
le brancher et accepter la clé RSA. Ensuite :

```powershell
powershell -ExecutionPolicy Bypass -File .\install-debug.ps1
```

Pour une installation sans câble, transférer `app-debug.apk` sur le téléphone,
l'ouvrir depuis l'application Fichiers et autoriser ponctuellement
`Installer des applications inconnues` pour cette application.

Le build `debug` sert aux essais personnels. Une diffusion Play Store doit
utiliser un bundle `release` signé avec une clé privée conservée hors du dépôt.

## Carnets pour tablette

Sur tablette, l’arbre de fichiers reste à gauche et les fichiers ouverts sont
accessibles en haut. Maintiens un dossier pour créer l’un des huit types
proposés à cet endroit. Retour revient à l’arbre et garde l’onglet ouvert.
Le bouton sur le bord de l’arbre ouvre ou ferme la barre latérale.
`Clavier` met le texte en forme, `Photo` importe, déplace, redimensionne et
pivote une image et `Stylet`
écrit par-dessus les deux, sur la même feuille. Les stylets passifs et le doigt
fonctionnent également dans ce mode. `Stylet seul` réserve l’encre aux stylets
reconnus par Android. Deux doigts déplacent ou zooment la feuille pendant le
dessin. Le menu du stylet propose aussi l’opacité et trois formes.
En mode `Clavier`, `+ Zone` insère du texte à l’endroit touché. La feuille
continue s’étend aux bords ou avec `+ Largeur` et `+ Hauteur`. Les motifs à points et
quadrillés disposent d’un réglage d’espacement par axe.
Les carnets enregistrent automatiquement. Les notes Markdown disposent aussi
d’un enregistrement automatique et des modes `Éditer`, `Split` et `Aperçu`.
Retour ou changer de fichier enregistre les modifications en attente.
Dans `Réglages > Apparence`, tu peux modifier le zoom de l’application, la
taille du texte et la police.
Sur le site, retrouve l’APK dans `Fonctions > Outils > Télécharger l’APK Android`.
