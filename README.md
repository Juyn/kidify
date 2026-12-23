# Kidify

Un lecteur Spotify simplifié pour enfant, sur Android 11 et plus. Les parents choisissent les histoires, les livres audio et la musique, et fixent les heures d'écoute. L'enfant ne voit que ce qui a été choisi.

L'app s'installe avec un APK, sans passer par un store. Elle pilote l'appli Spotify du téléphone, qui doit être installée. Il n'y a pas de serveur : les réglages et la connexion restent sur le téléphone.

<p>
<img src="docs/captures/accueil.png" width="180" alt="Accueil de l'enfant, avec l'heure de fin d'écoute">
<img src="docs/captures/serie.png" width="180" alt="Épisodes d'une série, du plus récent au plus ancien">
<img src="docs/captures/lecteur.png" width="180" alt="Lecteur avec trois gros boutons">
<img src="docs/captures/nuit.png" width="180" alt="Écran de nuit, en dehors des heures d'écoute">
</p>

*Captures prises dans un émulateur, avec des titres et des pochettes inventés.*

## Ce que fait l'app

**Côté enfant**
- Des histoires avec leurs épisodes, du plus récent au plus ancien.
- Une page « Nouveautés » : les épisodes de moins de 30 jours, pas encore terminés, de ses séries favorites.
- Des livres audio, avec les heures qui restent et la date de remise à zéro.
- De la musique : playlists et artistes.
- Le choix de la sortie : téléphone, Bluetooth, Spotify Connect ou Google Cast.

**Côté parents**, derrière un code à 4 chiffres et, si on l'active, l'empreinte ou le visage
- Ajouter, masquer ou supprimer des contenus.
- Régler les heures d'écoute, séparément pour la semaine et le week-end. La lecture se coupe toute seule.
- Autoriser 15, 30 ou 60 minutes de plus en dehors des heures.
- Régler le compteur de livres audio.

<p>
<img src="docs/captures/livres.png" width="180" alt="Livres audio et heures restantes">
<img src="docs/captures/nouveautes.png" width="180" alt="Nouveaux épisodes des séries favorites">
<img src="docs/captures/enceintes.png" width="180" alt="Choix de l'enceinte">
<img src="docs/captures/parents.png" width="180" alt="Coin des parents">
<img src="docs/captures/ajouter.png" width="180" alt="Ajout d'un contenu">
<img src="docs/captures/derogation.png" width="180" alt="Autorisation d'écoute supplémentaire">
</p>

## Avant de commencer

Il vous faut :
- un téléphone Android 11 ou plus, avec l'appli Spotify installée ;
- un compte Spotify Premium pour créer l'accès développeur (celui d'un parent) ;
- un compte Spotify pour l'enfant, par exemple un compte membre d'un forfait Famille. Les comptes gérés pour les moins de 13 ans n'ont pas les podcasts, donc pas les histoires publiées sous cette forme ;
- pour les livres audio, un compte qui y a droit. Dans un forfait Famille, seul le titulaire a des heures incluses ; les autres membres ont besoin de l'extension Livres audio+.

## Installation

### 1. Créer votre accès Spotify

Chaque famille utilise son propre identifiant. L'app n'en contient aucun.

1. Ouvrez le [tableau de bord développeur de Spotify](https://developer.spotify.com/dashboard) avec le compte Premium du parent.
2. Créez une app. Le nom et la description sont libres. Cochez **Web API**.
3. Dans **Redirect URIs**, ajoutez exactement `monposte://callback`.
4. Dans **User Management**, ajoutez le nom et l'e-mail du compte Spotify de l'enfant. Sans cela, l'app ne pourra pas lire son compte.
5. Copiez le **Client ID**. Le Client Secret ne sert pas : ne le donnez à personne.

### 2. Installer Kidify

1. Sur le téléphone, connectez l'appli Spotify au compte de l'enfant.
2. Téléchargez l'APK depuis la page [Releases](../../releases/latest) et ouvrez-le. Android demande d'autoriser l'installation depuis cette source.

### 3. Premier lancement

1. Choisissez un code parent. S'il est oublié, il faut effacer les données de l'app et tout régler de nouveau.
2. Activez l'empreinte ou le visage si vous le voulez. Toute empreinte enregistrée sur le téléphone ouvrira le coin des parents, même celle de l'enfant.
3. Collez le Client ID, touchez **Se connecter à Spotify** et connectez-vous avec **le compte de l'enfant**.

### 4. Régler le coin des parents

1. Tant que l'encadré **Pour couper à l'heure exacte** est affiché, touchez **Autoriser**. Sans ces autorisations, Android peut retarder la coupure quand l'écran est éteint.
2. **Contenus autorisés** : cherchez un titre, ou partagez-le depuis l'appli Spotify vers Kidify.
3. **Horaires d'écoute** : au départ, 7 h 30 à 20 h 30 en semaine et 8 h à 21 h le week-end.
4. **Compteur de livres audio** : indiquez les heures par mois, le jour de remise à zéro et le temps restant affiché par Spotify.

### Mettre à jour

Installez le nouvel APK par-dessus l'ancien. Les réglages restent, à condition que les deux APK soient signés avec la même clé.

## En cas de souci

| Ce qui se passe | Quoi faire |
|---|---|
| La connexion est refusée | Vérifiez l'adresse `monposte://callback` et la présence du compte de l'enfant dans User Management. |
| « Ça n'a pas marché » à la lecture | Lisez « Dernier souci », en bas du coin des parents. |
| Spotify s'ouvre au lieu de rester en arrière-plan | L'app le réveille sans l'afficher, et ne l'ouvre qu'en dernier recours. Vérifiez que Spotify est connecté au compte de l'enfant. |
| Un Google Cast manque dans la liste | Lancez un titre, puis touchez **Autres enceintes**. Sinon, choisissez l'enceinte une fois dans l'appli Spotify. |
| Le compteur de livres est faux | Recopiez le temps affiché par Spotify dans **Compteur de livres audio**. |

## Limites à connaître

- **Règles de Spotify** : ses [conditions pour développeurs](https://developer.spotify.com/policy) interdisent les produits destinés aux enfants. Spotify peut couper votre accès développeur sans prévenir.
- Spotify ne donne pas le temps de livre audio restant. L'app le compte elle-même et manque ce qui est écouté ailleurs.
- Si quelqu'un relance la musique directement sur une enceinte pendant la nuit, la coupure peut prendre jusqu'à 10 minutes.
- L'appli Spotify n'est pas verrouillée : un enfant qui a le téléphone en main peut l'ouvrir.
- Le réveil de Spotify en arrière-plan et les Google Cast dépendent du téléphone. Ils n'ont pas été vérifiés sur beaucoup de modèles.

## Compiler soi-même

Il faut un JDK 17 ou plus et le SDK Android 36. Indiquez le dossier du SDK dans `local.properties` (`sdk.dir=/chemin/vers/sdk`) ou dans `ANDROID_HOME`.

```sh
./gradlew testDebugUnitTest   # tests des horaires, du compteur et des nouveautés
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

Pour un APK signé avec votre clé, créez-la puis ajoutez `keystore.properties` à la racine. Ces deux fichiers sont ignorés par Git : gardez-les en lieu sûr et ne les publiez pas.

```sh
keytool -genkeypair -keystore kidify.jks -alias kidify -keyalg RSA -keysize 3072 -validity 10950
```

```properties
storeFile=kidify.jks
storePassword=votre-mot-de-passe
keyAlias=kidify
```

Utilisez le même mot de passe pour la clé et le fichier, puis lancez `./gradlew assembleRelease`.

### Essayer sans compte Spotify

`tools/faux_spotify.py` imite l'API avec des contenus inventés. Il s'utilise depuis un émulateur, avec la version debug :

```sh
python3 tools/faux_spotify.py
adb shell am start -n fr.monposte/.MainActivity --es fake http://10.0.2.2:8099
```

### Où trouver quoi

Le code est dans `app/src/main/java/fr/monposte/` (l'identifiant garde l'ancien nom de l'app, pour que les mises à jour s'installent).

| Fichier | Rôle |
|---|---|
| `Rules.kt` | Horaires, compteur, tri des épisodes. Sans dépendance à Android, donc testé. |
| `Store.kt` | Réglages et code parent |
| `Spotify.kt` | Connexion et appels à l'API Web |
| `Engine.kt` | Lecture, coupure, réveil de Spotify, enceintes |
| `KidUi.kt`, `AdultUi.kt`, `Ui.kt` | Écrans de l'enfant, des parents, et éléments communs |

## Mentions

Projet personnel, sans lien avec Spotify. Spotify est une marque de Spotify AB.

Polices : Atkinson Hyperlegible et Bricolage Grotesque, sous licence SIL OFL (voir `licences/`).
