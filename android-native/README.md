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
2. Dans le premier assistant, installer `Android SDK Platform 36`,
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

L’icône `Plein écran` à droite des onglets ouvre le document sur toute la
surface. Le carnet garde la page et l’outil en cours. L’icône flottante, en haut
à droite, ou le bouton Retour rétablit les bandes de l’interface.

Sur tablette, l’arbre de fichiers reste à gauche et les fichiers ouverts sont
accessibles en haut. Maintiens un dossier pour créer l’un des huit types
proposés à cet endroit. Retour revient à l’arbre et garde l’onglet ouvert.
Le bouton sur le bord de l’arbre ouvre ou ferme la barre latérale.
En mode `Clavier`, `+ Zone de texte` permet de dessiner une zone à la taille voulue;
ses poignées la redimensionnent. La mise en forme et Ctrl+B/I/U s’appliquent aussi
aux prochains caractères tapés. En mode `Photo`, sélectionne une image pour la
déplacer, tirer sa poignée, la faire pivoter et choisir son plan par rapport au texte.
L’encre reste au premier plan. `Lecture` fait défiler toutes les pages à la suite.
Si l’encre s’affiche mal sur un appareil, désactive `Encre instantanée` dans `Réglages du papier`.

En mode `Stylet`, le stylet actif écrit et un doigt déplace la feuille. Deux doigts
permettent aussi de la déplacer ou de zoomer au milieu du geste. Active
`Dessiner au doigt` pour écrire avec un doigt ou un stylet passif. Les outils du
stylet comprennent l’opacité et trois formes.

Maintenir un bouton du stylet en écrivant donne la gomme ou le surligneur le temps du
geste; un clic garde l’outil. `Gestes du stylet` affiche le signal reçu et règle les
actions, y compris les gestes du Focus Pen Pro de Xiaomi. En mode `Clavier`, glisser
le stylet déplace la feuille. Ctrl+Z et Ctrl+Y parcourent l’historique de la page.
Le Focus Pen Pro n’a pas de bouton. Si le pincer ouvre le menu de HyperOS, change le réglage
de la tablette : `Paramètres › Stylet et clavier › Stylet › Actions`, avec une autre action que
le panneau de raccourcis pour `Pincer`, et une action différente pour `Taper deux fois`.

L’icône de livre d’une note Markdown crée un carnet paginé à côté d’elle. Dans une zone
de texte, le Markdown tapé ou collé est mis en forme. L’icône d’export du carnet
enregistre le JSON et le PDF dans `Téléchargements/Opuscule`.

La feuille continue s’étend vers le bas ; sa largeur se règle avec `+ Largeur`. `Réglages du papier` regroupe ses dimensions,
les motifs et les espacements. Les carnets et les notes Markdown enregistrent
automatiquement. Le zoom Markdown est commun à `Éditer`, `Split` et `Aperçu`.
Un carnet illisible peut être rechargé ou restauré depuis l’historique après confirmation.
Retour ou changer de fichier enregistre les modifications en attente.
Dans `Réglages > Apparence`, tu peux modifier le zoom de l’application, la
taille du texte et la police.
Sur le site, retrouve l’APK dans `Fonctions > Outils > Télécharger l’APK Android`.
