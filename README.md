<p align="center"><img src="app/src/main/res/drawable/livetv_wordmark_iptv.png" alt="NuvioMate" width="420"></p>

# NuvioMate

> **NuvioMate est un fork de [homelessbrian/NuvioPlusIPTV](https://github.com/homelessbrian/NuvioPlusIPTV) (Nuvio + IPTV).** L'app, sa TV en direct, son Sport, son Multiview et tout le reste sont le travail de [homelessbrian](https://github.com/homelessbrian) et des contributeurs qu'il cite (dont [ghbarker](https://github.com/ghbarker)), eux-mêmes basés sur [NuvioTV](https://github.com/NuvioMedia/NuvioTV). Tout le mérite de l'app leur revient.
>
> NuvioMate ajoute par-dessus un guide plus proche de TiviMate, des corrections du replay et une traduction française plus complète. Les mises à jour du projet d'origine y sont intégrées régulièrement. Le code reste sous la même licence, [GPL-3.0](LICENSE).
>
> Les problèmes liés aux changements de NuvioMate ne concernent pas l'auteur d'origine : merci de ne pas les lui signaler. Le code Downloader, les versions publiées et les liens (Discord, Ko-fi…) de la présentation d'origine plus bas concernent l'app d'origine, pas NuvioMate.

## Changements de NuvioMate

### Nom et logo
- **Nom NuvioMate** dans toutes les langues, et identifiant `com.nuviomate.tv` : l'app s'installe à côté de Nuvio et de Nuvio + IPTV, sans les remplacer.
- **Logo NuvioMate** (bouton lecture arrondi et petit point) : icône et bannière TV dans les 6 couleurs d'icône, logo dans la couleur du thème au démarrage, dans le menu latéral, les paramètres, la sélection de profil, l'écran de connexion et les pages de configuration ouvertes sur le téléphone. Désactiver **Utiliser l'icône NuvioMate** (Paramètres › Apparence › Icône et bannière de l’application) remet les icônes d'origine de Nuvio.
- **Mises à jour dans l'app depuis ce dépôt :** NuvioMate propose les versions publiées dans les [releases de druide93/NuvioMate](https://github.com/druide93/NuvioMate/releases), et non plus celles de Nuvio + IPTV.
- **Canaux Stable et Bêta** (Paramètres › À propos) : une version marquée « pre-release » sur GitHub est une bêta, proposée seulement sur le canal Bêta. Les autres sont proposées sur les deux canaux. Le numéro de version ne compte plus : toutes les versions NuvioMate ont un suffixe, puisqu'elles partent d'une bêta de Nuvio. Une nouvelle installation démarre sur Stable.
- **NuvioMate Dev :** la version de développement s'installe à côté de NuvioMate, avec ses propres données, son nom et une icône marquée DEV. Elle ne se met pas à jour depuis l'app.

### Guide style TiviMate
Avec l'option **Guide style TiviMate** (paramètres de la TV en direct, avec la taille du guide) :
- **Grille :** colonne des chaînes sans case, noms en gras, chaîne en lecture en bleu avec ▶. Cases avec le titre seul et des coins légèrement arrondis, ligne sélectionnée un peu plus claire. Date et heure en bleu au-dessus des chaînes, ligne « maintenant » fine et bleue. Marge de gauche réduite, grille jusqu'au bord droit de l'écran.
- **Groupes :** une fois ouverte, la liste des groupes occupe toute la hauteur à gauche, et l'en-tête se décale à côté.
- **En-tête :** grand aperçu, ligne de la chaîne, titre, horaire avec une petite barre de progression et le temps restant, description sur plusieurs lignes.
- **Bandeau d'infos du lecteur :** fond sombre uni dont la transparence suit le réglage existant, sans liseré blanc, étiquettes grises. Les informations et les boutons ne changent pas.

### Guide (tous styles)
- **Émissions qui se chevauchent dans le guide du fournisseur :** la plus ancienne s'arrête au début de la suivante, et une même émission listée deux fois n'apparaît plus qu'une fois. Les cases ne s'empilent plus les unes sur les autres.

### Replay
- **Télécommande pendant un replay :**
  - **◀ / ▶** avancent ou reculent tout de suite et affichent la barre complète, la barre de progression sélectionnée : les appuis suivants continuent d'avancer dans l'émission. Avant, seul le petit bandeau s'affichait.
  - **▲ / ▼** affichent les informations de la chaîne et de l'émission, la barre de progression sélectionnée, au lieu de changer de chaîne. **CH+ / CH−** changent toujours de chaîne.
  - Un bouton **● Direct** dans la barre, à côté de la roue crantée, revient au direct de la chaîne. Il n'était que dans le menu des options.
- **Écran d'attente au lancement d'un replay :** en plein écran, le logo de la chaîne (son nom si elle n'en a pas) et « Chargement du replay » s'affichent jusqu'à la première image, au lieu de la dernière image du direct figée sous un petit « Chargement… ». Ça vaut pour un replay choisi dans le guide, « Regarder depuis le début » et un retour en arrière depuis le direct.
- **Même écran pour un saut vers une partie pas encore chargée :**
  - **Saut hors de la copie sauvegardée sur la box** (le replay est redemandé au fournisseur) : l'image du moment est gardée, figée et assombrie, sous le logo et « Chargement du replay ». Si elle ne peut pas être gardée (chaîne protégée, image noire), l'écran est noir.
  - **Saut dans un replay HLS au-delà de ce qui est en mémoire** : le même écran, en transparence sur la dernière image, si rien n'apparaît au bout de 0,6 s.
  - Les sauts dans la partie déjà sauvegardée restent instantanés, sans écran.
- **Plus d'à-coup après un saut hors de la copie** : l'écran d'attente ne laisse plus voir une demi-seconde de vidéo avant un nouveau « Chargement… ». Le lecteur ne relit la liste des morceaux de la copie que toutes les 10 s. Lancé dès le premier morceau (2 s), il jouait ce morceau depuis la minute ronde (les liens de replay commencent à la minute), puis attendait sa relecture suivante, et seulement alors sautait au moment demandé.
  - La copie démarre maintenant directement au moment demandé, une fois qu'elle en contient 13 s de plus. L'attente dure 10 s au plus : avec un fournisseur lent, le replay démarre le plus près possible de ce moment.
  - L'écran d'attente reste jusqu'à ce que la vidéo joue, pas seulement jusqu'à sa première image.
  - Même chose au lancement d'un replay : la vidéo ne s'arrête plus après ses 2 premières secondes. En contrepartie, la première image arrive un peu plus tard, le temps de sauvegarder ces 13 s.
- **Saut dans la partie la plus récente de la copie** (pas encore relue par le lecteur) : la copie est relue à partir de ce point, sous l'image figée et le logo, au lieu d'une image figée jusqu'à 10 s.
- **Saut pendant qu'une copie se prépare** : si le point visé y est déjà, ou le sera bientôt, la copie démarre là, au lieu d'être jetée et redemandée au fournisseur. Choisir à nouveau le même replay ne relance plus son chargement.
- **Retour dans l'app pendant un replay** : un saut fait entre-temps est gardé, un replay en pause reste en pause, et la touche Accueil pendant un chargement ne lance plus le son derrière l'écran d'accueil.
  - Plus d'une minute après le début du lien, le replay est redemandé au fournisseur à partir de ce point. Avant, la copie repartait du début du lien et la lecture restait bloquée sur « Chargement… ».
  - Un replay Stalker en pause ne joue plus un instant au retour, le temps que son lien arrive.
- **Pause gardée** : un saut qui redemande le replay au fournisseur, une reconnexion ou un lien de secours laissent en pause un replay en pause. Pause pendant un chargement (après un saut ou une coupure) est maintenant prise en compte, au lieu de laisser la vidéo repartir une fois chargée.
- **Replay Stalker loin dans l'émission** : un lien Stalker commence toujours au début de l'émission. Au-delà d'une minute, il est lu directement chez le fournisseur et placé au bon moment, au lieu de repartir du début. Si le portail ne permet pas de se placer dans le fichier, la copie reprend comme avant.
- **Barre de progression pendant un chargement** : elle reste sur le point visé. Avant, elle sautait, et le titre pouvait passer à l'émission suivante.
- **Saut de moins d'une minute** sur un replay lu directement chez le fournisseur : il n'était pas pris en compte, le replay repart maintenant au bon endroit.
- **Replay choisi pendant que le fuseau horaire du fournisseur est recherché** : un saut ne l'annule plus, et il ne repart plus en fond si l'on quitte le plein écran entre-temps.
- **Retour au début (⏮) :** sur les chaînes avec replay, le bandeau du lecteur plein écran a un bouton ⏮. Dans un replay ou un enregistrement, il revient au début. En direct, il relance l'émission en cours depuis son début.
- **Reculer depuis le direct :** en direct ou en pause sur une chaîne avec replay, ⏪, ⟲30 et la barre de progression reculent aussi au-delà de ce que garde la pause. Une fois la touche relâchée, l'émission reprend par le replay à partir de ce moment. Avancer jusqu'au direct, sur une émission encore à l'antenne, ramène au direct.
- **Démarrage en 2 s environ** (TF1 : 1,8 s au lieu de 9,2 s) :
  - l'app attend moins longtemps avant de demander le replay au fournisseur, et redemande 2 s après un refus ;
  - avec **Préférer HLS pour le replay** désactivé, le replay est demandé en TS, même sur une chaîne en m3u8 ;
  - avec l'option activée, un replay HLS qui n'affiche rien passe au TS au bout de 6 s au lieu de 15 ;
  - le premier morceau est coupé au début d'une image, même quand le flux ne le signale pas.
- **Copie supprimée en quittant la TV en direct** (retour à l'accueil, ou ouverture du lecteur de Nuvio) : avant, la sauvegarde continuait jusqu'à la fin de l'émission, à environ 35 Mo par minute, et la copie restait sur la box jusqu'à la chaîne suivante ou au redémarrage de l'app.
- **Sauvegarde qui reprend après une coupure :** un replay coupé en cours de téléchargement redemande la suite du même fichier, au lieu de s'arrêter là. Si le fournisseur ne sait pas reprendre en cours de fichier, la partie déjà sauvegardée est sautée et la sauvegarde continue.
- **Sauts dans la partie déjà sauvegardée** sans recharger tout le flux.
- **Fournisseur qui ralentit fortement** après un démarrage rapide : nouvelle connexion, qui reprend au même endroit.
- **Enchaîner les replays** ne coupe plus la nouvelle sauvegarde (les démarrages de 30 à 60 s ont disparu), et la lecture gèle moins près de la fin de la partie sauvegardée.
- **Diagnostic :** le rapport de démarrage s'écrit aussi dans les journaux système (`adb logcat -s NuvioReport`), avec la vitesse de sauvegarde toutes les 30 s. Il indique aussi quand le fournisseur a répondu, quand le premier morceau était prêt et s'il a été coupé au début d'une image.

### Traduction française
- **Textes écrits directement dans le code** (guide, lecteur, Sport, Enregistrements, Calendrier, Multiview, menus) : affichés en français quand l'appareil est en français. Le temps restant s'affiche par exemple « 1h 23min restantes ».
- **Titres en majuscules et menus terminés par « … » :** traduits eux aussi. Ça couvre les catégories du menu d'une chaîne (REGARDER, CETTE ÉMISSION, ENREGISTRER…), les sections des Enregistrements, de Sport et du Calendrier, et les menus comme « Renommer la chaîne… ».
- **Phrases avec un nom, un nombre ou une heure :** traduites en entier, dans l'ordre des mots du français. Par exemple : Enregistrement de « Journal » programmé (20:30), ou : 3 chaînes copiées dans Sport. Ça concerne le menu d'une chaîne, l'écran Enregistrements, la programmation d'un enregistrement, les messages après « Enregistrer » et l'enregistrement d'un match.
- **Heures des enregistrements** au format de l'appareil : 20:30 plutôt que 8:30 PM.
- **Fichiers de traduction :** compléments aux traductions françaises du projet d'origine.

## Compilation

Pour compiler NuvioMate soi-même. Rien de cette partie ne change l'app installée.

- **Branches :**
  - `dev` reçoit le travail en cours et les mises à jour du projet d'origine (son `main`, c'est-à-dire ses versions publiées, pas son `dev`). NuvioMate Dev se compile depuis cette branche.
  - `main` ne contient que les versions publiées : une fois `dev` testée, elle est fusionnée dans `main`, et la release se fait depuis `main`.
  - Le bouton « Sync fork » de GitHub n'est pas utilisé : il fusionnerait la branche du même nom du projet d'origine (son `dev` dans `dev`, son `main` directement dans `main`).
- **Compilations release** (`assembleFullRelease`) : elles s'installent sous `com.nuviomate.tv`.
- **Publier une mise à jour :** sur `main`, `scripts/nuviomate_release.sh` choisit la version suivante (`1.2.0-beta.2.nuviomate.1.1`, `.nuviomate.1.2`… : la version de Nuvio, inchangée, plus la version NuvioMate X.Y ; `--major` passe à X+1, par exemple `1.4` → `2.0`), compile les APK signés, les copie dans `../apk-nuviomate/<version>/` et pose le tag git. Il reste à pousser `main` puis à créer la release GitHub sur ce tag avec les APK : les apps installées la proposent alors. Avec `--beta`, la page GitHub s'ouvre avec « Set as a pre-release » coché : seul le canal Bêta la reçoit. Décocher la case plus tard en fait la version stable, avec les mêmes APK. `--dry-run` affiche seulement la version.
- **Compilations debug (NuvioMate Dev)** : toujours signées avec la clé de debug standard, sous `com.nuviomate.tv.debug`, à côté de NuvioMate et de l'app officielle. `scripts/nuviomate_dev.sh` compile et installe sur la télé (ou `scripts/nuviomate_dev.sh emulator-5554`), sans lancer l'app.
- **Logo :** les icônes, bannières et logos sont générés par `scripts/nuviomate_brand.py` (Python avec Pillow, police Avenir Next de macOS), à lancer depuis la racine du dépôt.
- **Clé TMDB :** à mettre dans `local.properties` sur la ligne `TMDB_API_KEY`. Le modèle `local.example.properties` la montre, et la clé v3 est gratuite sur themoviedb.org. Sans elle, la compilation affiche un avertissement : tous les appels à TMDB échouent, et la fiche d'un film ou d'une série montre les acteurs sans photo, sans illustrations ni bandes-annonces TMDB.

---

<p align="center"><em>Présentation de l'app d'origine (en anglais) :</em></p>

<div align="center">

# Nuvio + IPTV

**Everything in Nuvio, plus everything IPTV: a TiviMate-style Live TV guide, Multiview for up to four channels at once, a Sports hub that finds every game on your own channels with a live game panel, a Calendar of your shows, movies and games, catch-up, recordings that skip the commercials, your provider's movies and series in a tidy Nuvio-style view, downloads to watch offline, and a built-in VPN for your playback, all in one app for Google TV, Android TV and Fire TV. Your setup follows your Nuvio account, and there's a [phone app](https://github.com/homelessbrian/NuvioPlusIPTV-Mobile) too.**

[![Latest release](https://img.shields.io/github/v/release/homelessbrian/NuvioPlusIPTV?include_prereleases&label=latest&style=for-the-badge)](https://github.com/homelessbrian/NuvioPlusIPTV/releases)
[![Downloads](https://img.shields.io/github/downloads/homelessbrian/NuvioPlusIPTV/total?style=for-the-badge)](https://github.com/homelessbrian/NuvioPlusIPTV/releases)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue?style=for-the-badge)](LICENSE)
[![Based on Nuvio](https://img.shields.io/badge/based%20on-NuvioMedia%2FNuvioTV-8A2BE2?style=for-the-badge)](https://github.com/NuvioMedia/NuvioTV)
[![Discord](https://img.shields.io/badge/chat-Discord-5865F2?style=for-the-badge&logo=discord&logoColor=white)](https://discord.gg/QjrhNt3pK5)
[![Support on Ko-fi](https://img.shields.io/badge/support-Ko--fi-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/homelessbrian)

**Downloader code: 6532491**

[What's new](#-new-in-this-update) · [Multiview](#-multiview) · [Sports hub](#-sports-hub) · [On Demand](#-on-demand) · [Calendar](#-calendar) · [VPN](#-built-in-vpn) · [Sync](#-your-setup-everywhere) · [Phone app](#-on-your-phone-too) · [Download](#-installation) · [Features](#-features) · [Setup](#-getting-started) · [Remote controls](CONTROLS.md) · [Report a bug](#-bug-reports-feature-requests--league-requests) · [Discord](https://discord.gg/QjrhNt3pK5) · [Support](#-support-the-project)

</div>

---

## 🆕 New in this update

- **⏭️ Skip commercials in recordings (BETA):** the TV finds the ad breaks in your finished recordings. During a break a **Skip ad** pop-up appears already highlighted, so just press OK, or let it skip them for you.
- **🎞️ On Demand Tidy View:** one switch turns your provider's movies and series into a Nuvio-style page: Trending, Popular and Top Rated rows, every title sorted into Genres, and a Directors collection.
- **📥 Downloads:** save movies and episodes to the TV, an SD card or a USB drive and watch them offline, from On Demand, Home or a title's page. Downloads has its own spot in the side menu and a Home row.
- **🏟️ Live game panel:** while a game plays, the play bar's **Game** button shows the live table, events, stats, line-ups and top players, in every sport, plus an optional goal pop-up.
- **🧩 Channels from add-ons:** add an add-on's channel list (like Pengu Play or CNCVerse Bridge) as a Live TV playlist, with the add-on's own guide.
- **🎮 Remote buttons:** choose what every button does on every screen, and use app buttons like Netflix or YouTube inside Nuvio.
- **📺 Live TV:** faster Rewind Anytime start, **Group duplicate channels**, **Channel filters**, **Simple Live TV**, audio sync for each channel, and subtitle size and position.
- **⏺️ Recordings:** **Keyword recording**, renaming, **Recording optimization** to save space, and a Recordings row for Home.
- **🏆 Sports:** channel checks with quality badges, a tidier top bar with a clock, possession and batting icons, and per-league choices.
- **⚡ Faster and lighter,** with fixes for TVs with little memory and very big playlists.
- **Built on Nuvio 1.2.0-beta.4.**

---

## 🖥️ Multiview

Watch several channels, or several games, side by side.

- **Up to four at once:** open it from the guide's top row or the **Multiview** button on the play bar, or choose **Add to Multiview** in a channel's menu.
- **Layouts with pictures:** 1 screen, 2 side by side, 2 stacked, three ways to show 3, and 4 (2 × 2, or one big + three). It opens in the layout you used last.
- **Pick channels like overlay mode:** a see-through list of your groups and channels with what's on now, plus a **Sports** tab of live games. OK on a game plays it; hold OK for its other streams or its Sports page.
- **Filter the games:** chips over the Sports tab for My Sports, All Events, Live Now and each sport that's on.
- **The sound follows the pane you're on.**
- **One pane full screen:** hold OK on a pane to make it full screen, and Back takes you to all your panes, still playing.
- **Out of the way:** pane names, numbers and the highlight fade away with the top bar.
- **Keeps itself going:** a pane that drops reconnects by itself, and one that won't play moves to a backup copy of the channel.

---

## 🏆 Sports hub

Sports in the side menu shows scores and schedules, and works out **which of your own channels are showing each game**. No more scrolling through sports channels to find the match.

### Your teams, front and center
- **My Sports:**
  - **The big card:** your next games in your teams' colors. Left and Right flip through them.
  - **Live & Upcoming,** then a row for every team, country, league and name you follow.
  - **Your order:** arrange the rows how you like.
- **All Events:** every game in your region's leagues plus every league and team you follow (scores for every league, wherever you are), with a live count. **Day tabs** run from a week back to a week ahead.
- **Edit League List:** a bar on All Events removes leagues you never want to see (and brings them back).
- **Your choice per league:** show scheduled events, TV guide listings or both, and hide guide titles you don't want (like a radio show) under **✎ Follow Teams & Leagues**.
- **One card per event,** even when it's listed under different names.
- **A preview beside the list:** with nothing playing, the highlighted game shows large with its league table, both teams marked. On My Sports, the top half follows the card you're on.
- **Follow anything:**
  - **Teams, countries, whole leagues,** or a **name** (a player, driver or fighter) to catch any show that mentions it.
  - **One search** finds teams and leagues alike.
  - **Following a club includes its cups** and European games.
- **Where they stand:** each team's row on My Sports says where it is in its league ("2nd in Premier League").

### 🏆 Tables
- **🏆 Tables** in the Sports top bar: your leagues across the top, the table below, opened on your team. The video keeps playing beside it.
- **College:** records, a conference column and a tab for each conference.
- **Football:** played, won, drawn, lost, goal difference and points, the **last five** as coloured squares, **▲ / ▼ place changes** since the last round, and coloured edges for **Champions League, Europa League and relegation** places.
- **US sports:** **Division / Conference / League** views, clinched marks (x, y, z, e) and **playoff lines** (Play-In too for the NBA).
- **Racing:** F1, NASCAR and IndyCar drivers' standings, with points behind the leader.
- **Team colours** on every row, and your team outlined in gold.
- **Team cards:** OK on a team for its record, home and away form, last three results, next game, **Watch now** (or Remind me), **Follow**, and **all its games**.
- **Players:** a team's page has a **Players** list and player profiles.
- **From a game:** OK on a game's Table panel opens the whole table with both teams marked.

### 📡 League Networks
- **Each league's own channel in one place:** NFL Network, NFL RedZone, NBA TV, MLB Network, MLB Strike Zone, NHL Network, Golf Channel, Tennis Channel, LaLiga TV and more, found in your own playlists.
- **What's on now and next** on each one, with HD, FHD and SD copies combined.
- **Pick a different channel by hand** (hold OK) if the app chose the wrong one, or go back to automatic. A network the app couldn't find still has its tile: press OK on it to choose the channel yourself.

### 200+ leagues and competitions
- **Your region first:** each region gets its own leagues by default (NFL and NBA show by default in the US and Canada). Follow any league to add it.
- **US sports:** NFL, NBA, NHL, MLB, WNBA, MLS, college football, basketball, hockey and baseball, plus CFL, UFL and G League.
- **More hockey and baseball:** AHL, ECHL, PWHL, OHL, WHL, QMJHL, USHL and Minor League Baseball, with scores, tables and game pages. Also the World Baseball Classic, the Little League World Series and Caribbean winter baseball.
- **College:** lacrosse, soccer, softball, volleyball and field hockey too.
- **Football (soccer):**
  - **The UK:** Premier League down to the National League, the FA Cup, Carabao Cup, Scottish leagues and cups, and the WSL.
  - **Europe:** the Champions League, Europa League, LaLiga, Serie A, Bundesliga, Ligue 1, Eredivisie, Primeira Liga, and their cups.
  - **Further afield:** the Libertadores, Brazil, Argentina and leagues across South and Central America, the Saudi Pro League, J1, the A-League and more.
- **National teams:** follow England, France, USA and others for every game, from friendlies to the World Cup. Women's internationals have their own list.
- **Rugby:** the Six Nations, Nations Championship, Rugby Championship, World Cup, Premiership, URC, Champions Cup, Top 14 and Super Rugby. **AFL** too.
- **Cricket:** IPL, Big Bash, SA20, Major League Cricket and international Tests, ODIs and T20s.
- **Events:** UFC, PFL, F1, NASCAR, IndyCar, PGA Tour, DP World Tour, LPGA, LIV, and ATP and WTA tennis, with leaderboards, results and full fight cards. Fights are matched to your channels by both fighters' names.
- **Beyond ESPN:** from TheSportsDB, with scores about every 15 minutes on match days:
  - **non-league football:** the National League and the step below
  - **rugby league:** Super League, NRL and State of Origin
  - **cricket:** the T20 Blast
  - **ice hockey:** the Elite Ice Hockey League
  - **Gaelic games:** the National Football League
  - **netball:** the UK Netball Superleague and Super Netball
- **Handball:** the Handball-Bundesliga, Starligue, EHF Champions League and more. **Czech and Slovak** leagues too.
- **Wrestling and boxing schedules.** WWE and AEW shows are matched to your channels by show name.
- **Your TV guide fills the gaps:** darts, snooker, horse racing, cycling and cricket internationals are found in your own guide.

### 🧩 Sports addons
Have a sports addon installed in Nuvio, like **HighFly** or **StremVerse**? Sports now uses it too. There's nothing to set up.
- **Found automatically:** open a game and the app looks for it in your sports addons. While the page is open and nothing has shown up yet, it keeps checking, since streams usually appear close to the start.
- **Live streams in the channel list:** a game that's on shows the addons' streams in its channel list, after your own channels. They also show with the game's other channels in the backup list, Quick Channels and Multiview.
- **Replays & Highlights:** a finished game gets its own list of replays, highlights and recaps from your addons, for every sport, labelled **Full game**, **Condensed** or **Highlights**, best quality first.
- **No replays yet?** If you don't have it, the game page suggests the **Nuvio Live Sports** addon, which has replays of most games.
- **When it's over:** a replay or highlight that plays to the end takes you back to the game's page.
- **Start times** are read correctly whatever time zone the addon uses.
- **Recording and Fix Channel** work on your own playlist channels, not on an addon's streams.

### 🎬 Official highlights
- **Finished games** get official highlights and condensed games from ESPN, the NHL and MLB, plus YouTube highlights that play right in the app. They're in the same list as your addons' replays.
- **From the sports' own channels:** races, fights, golf, tennis, darts and more get highlights and full replays from official YouTube channels (UFC, F1, NASCAR, boxing promoters and others). Older games and past races keep theirs, and race, fight and tournament rows go back through the whole season.
- **Your choice:** **Settings → Sports → Replays & Highlights** has **Show Highlights** and **Show Condensed Games** switches.

### Watching
- **Watch on your channels:**
  - **Every channel showing the game,** best match first, with the playlist it comes from. HD, FHD and SD copies of a channel share one row.
  - **Your country's channels:** TV listings for each game add your own country's channels, and outside the US they come first. The channel airing the game at its start time is picked first.
  - **Labels:** each channel is marked **SHOWING IT** or **MAYBE**.
  - **Channels from:** show only one region's or language's channels (UK, US, Ireland, Canada, Australia, English, or a language), with the rest one click away. Game reminders and Watch now use them first too.
- **Games list in Quick Channels:** while you watch a live game, a **Games** list shows the league's other games. OK on one shows its channels.
- **Switch when a channel fails:** during a live game, if a channel won't start, drops or keeps freezing, the next channel showing it takes over.
- **Channel checks:** Sports can check a game's channels in the background (**Settings → Sports → Channel Checks**). Working channels go first, each with a quality badge (4K, FHD, HD, SD, plus 50/60 fps), and **Recheck** tries again on the ones that failed. Channels are compact rows with the playlist name on each.
- **Live game panel:** while you watch a live game, the play bar's **Game** button opens a panel over the video with the live table, events (goals, cards, injuries, tactical changes), stats, line-ups and top players, for every sport. It also opens from the Games list, and an optional **goal pop-up** tells you when someone scores.
- **Overtime:** **Watch live channel** on a game marked Final tunes the broadcast if it's still going.
- **Fix Channel:** pick the right channel once, for one game, every game on that network, or every game for a team. Each network can have its own link under **Your Channel Links**. Choose **Find Channels** to look for more broadcasts of this game, even if you've already picked a channel.
- **Video window:** hold OK on a game to watch it on the Sports page while you keep browsing. Hold Back for full screen.
- **Watch from the start** on channels with catch-up.
- **Game pages:**
  - **a row of the day's games** along the top, then tabs for Stats, Line-ups, Top Players, Table, Win Chance, Match Info and Head to Head
  - **a line under every channel** saying whether it's showing the game now, later, or something else
  - **Top Players with photos:** the player of the game, every leader category, and a profile when you press OK
  - **team colours** across the page while a game plays, with a big score beside the video
  - the score by period, and the latest scoring as it happens
  - **before it starts:** form, the last meetings, match info, win chance and the table
  - **once it's on:** team stats, top performers or line-ups, and win chance as it changes
  - race and golf leaderboards, tennis matches and fight cards
  - **Up to a team** and OK for its team card
- **Scores everywhere:**
  - the score shows on Live TV's info bar when you're watching a game
  - **scoring alerts** pop up in the corner when your team scores, wherever you are in the app, and a **Full time / Final** alert shows the final score
  - **Score alerts on any game:** turn them on from a game's page, even for teams you don't follow
- **Spoiler-free:** the **Hide Scores** button in the Sports top bar keeps results off the screen until you're ready.
- **Possession and batting:** a ball or bat shows which team has the ball or is batting, with team records and college football Top 25 ranks.
- **A clock** in the Sports top bar, so you can keep an eye on the time while you browse.

### Never miss it
- **Remind me** on any game, and automatic reminders for your teams.
- **Switch automatically:** a minute before kick-off, with 10 seconds to cancel.
- **Record a game:** pick the channel and how long to record (1 to 6 hours, for overtime and extra time). Games set to record show **REC**.
- **On every TV and phone:** your teams, leagues and Sports settings follow your Nuvio account.

---

## 📅 Calendar

**Calendar** in the side menu shows what's coming for the things you care about.

- **What's on it:** new episodes of the shows you follow, when your movies come out in theaters and at home, and games for the teams you follow in Sports.
- **Works with Trakt and Simkl:** shows in your Trakt or Simkl library and shows you're watching are added automatically, no bells needed. MDBList works too.
- **Your Country:** sets which country's TV schedule Airing Today shows, and the movie release dates you see.
- **Views:** List, Week or Month. Choose the one it opens on under **Settings → Calendar → Opens In**.
- **Filters:** All, Shows, Movies, Sports and **On my TV**.
- **Events over several days:** F1, NASCAR and IndyCar weekends show each session on its own day and time, and golf and tennis tournaments show on every day they're on ("Day 2 of 4").
- **Airing today** (news and talk shows can be left out) and **Recently aired** (with **Unwatched only**).
- **Following:** a poster wall of everything you follow, with an info bar. Hold OK for Watch live, Record and Remind, on games too.
- **Follow a show:** ring the bell on its page, in Live TV or in Search. New episodes get a card in Continue Watching (with **Not today** to put it away until tomorrow), and Home's **Upcoming** row shows what's coming this week.
- **Hide Spoilers:** episodes past the next one you'd watch don't show their titles or pictures.
- **On my TV:** episodes that are in your Live TV guide. Watch live, record one, record every new episode, or get a reminder, even before it's in your guide.
- **The right channel:** choose the channel for a show or a whole network once. Change or forget them in **Settings → Calendar → Saved Channels**.

---

## 🔐 Built-in VPN

Protect what you watch without installing a separate VPN app. **Settings → VPN** imports a **WireGuard** or **OpenVPN** profile from your VPN provider and uses it for your playback.

> **Thank you to [ghbarker](https://github.com/ghbarker),** who built the VPN and contributed it to Nuvio + IPTV. This feature exists because of him.

- **Choose how much it protects:**
  - **Off:** playback uses your normal connection.
  - **HTTP streams only:** protects plain HTTP streams and leaves HTTPS alone.
  - **HTTP + HTTPS streams:** protects both.
  - **Full app:** protects everything the app does (Android asks you to allow it).
- **Import your provider's file:** WireGuard configs and self-contained OpenVPN profiles (UDP or TCP). If the profile needs a username and password, the app asks for them.
- **One choice for every profile,** or a separate one for just the Nuvio profile you're using.
- **Allow LAN access:** a switch on each profile so local add-ons and devices on your home network still work.
- **Updates too:** playlist and guide updates go through the VPN as well.
- **Comes with your setup:** your VPN profiles are carried to your other devices by Setup Sync and encrypted on each one.
- The same VPN is in the [phone app](https://github.com/homelessbrian/NuvioPlusIPTV-Mobile).

---

## ☁️ Your setup, everywhere

- **Setup Sync (Nuvio Account Sync):** sign in to Nuvio and your Live TV setup (playlists, guides, favorites, hidden and renamed channels, reminders, Sports and Calendar follows, VPN profiles and settings) is restored and kept in sync on every TV and phone with that account. You can **choose what to sync**.
- **A new TV in minutes:** sign in with the QR code and everything comes back by itself.
- **Encrypted:** your saved setup, including your IPTV logins, is encrypted before it's stored. Nothing is written to Nuvio's own servers.
- **In your control:** **Settings → Live TV → Setup Sync** has Sync Now, Restore Earlier Copy, Turn Off and Delete Saved Setup.
- **Seek preview:** Setup Sync remembers whether previews are on, when to make them and the storage limit. A new TV or Android phone can restore these choices even without a playlist. **Include 4K** stays on each device, and each device makes its own preview pictures.
- **Per TV:** audio passthrough, buffer size, match frame rate, aspect ratio, decoder and Dolby Vision options, and other choices that depend on a TV's screen, sound or memory stay on each TV. A backup file you restore yourself still carries them.
- **Combined, not overwritten:** favorites, hidden channels and your own groups are combined between devices item by item, and your channel and guide order stays the way you set it.
- **Profiles:** **Copy Settings** copies a profile's Live TV favorites, groups, channel order, hidden items, Sports and Calendar choices to another profile. **Keep Matched** keeps profiles the same, so a change on one applies to all (turn it off with **Stop Matching** in Profile Options).
- **Coming from Google Drive sync?** **Import from Google Drive** moves your Drive backup over in one step. Drive sync keeps working too.

---

## 📱 On your phone too

**[Nuvio + IPTV Mobile](https://github.com/homelessbrian/NuvioPlusIPTV-Mobile)** brings Live TV, the guide, Multiview, Sports, catch-up, recordings and On Demand to Android phones and tablets. Sign in to the same Nuvio account and it uses the same setup as your TV.

---

## ✨ Features

### 📺 A proper TV guide
- **TiviMate-style guide:** channels down the side, a timeline across, and a line marking "now" (which you can hide). It fits **8 or more channels** on screen.
- **Guide Size:** Compact, Standard, Large or Extra Large. It sets the size of overlay mode too.
- **Opens straight away:** the guide is on screen as soon as Live TV opens, and updates happen quietly in the background.
- **Past shows stay put:** shows that already aired stay in the guide when a guide update stops listing them (up to your **Past Shows Kept** setting).
- **Fast browsing:** hold Left to step back through earlier shows at double speed.
- **Channel filters** in the guide's ⚙ menu: show one language, or hide channels with no listings. A small tag shows while a filter is on, and your choice is kept and synced.
- **Shows in the guide:** guide search lists every airing of a show (past, on now and coming up). OK opens it to watch, replay, record or set a reminder.
- **Replay any hour:** on catch-up channels, past times with nothing listed can still be replayed, an hour at a time.
- **Rename a playlist** by holding OK on its heading in the guide.
- **Two-Line Channel Names** for long names.
- **Group list:**
  - **Opening it:** it slides out with a tap of Left.
  - **Grouping:** optionally grouped by playlist.
  - **Browse by channel name** (satellite-box style).
- **Open on Last Group:** Live TV opens on the group you were last watching.
- **Info panel** with a big show poster (or just the channel logo, if you prefer), time left, the description (as much as fits), the playlist it comes from, and a live preview window.
- **Make room for more channels:** a smaller info panel, and hiding numbers, logos, names or episode numbers.
- **Badges:** catch-up icons on channels that support it, and 4K / FHD / HD / SD badges on channels you've watched.
- **Change Logo:** pick a channel's logo from your playlists, your guides, logo libraries or TMDB, search for one, or send a link from your phone.
- **Playing channel:** a red outline marks the channel you're watching (you can turn it off).

### 🎬 Overlay mode (while watching)
- Press **Left** in full screen for a see-through guide over the video: the group's channels, the highlighted channel's schedule, and the show's details.
- **Left again** switches groups. **Right** opens the channel's full schedule, with a date picker.
- **Grouped by playlist** (when you have more than one), with headings you can fold, as in the guide.

### 📡 Your sources, your way
- **Multiple M3U playlists** and **multiple XMLTV guides,** merged into one guide.
- **A guide for each playlist:** paste its guide link when you add a playlist (on your phone too), and switch each playlist's guides on or off under **Guides**.
- **Stalker / Ministra portals** for Live TV and On Demand.
- **Channels from add-ons:** **Add channels from an add-on** brings in an add-on's channel list (like Pengu Play or CNCVerse Bridge) as a playlist. Add-ons with their own guide bring it with them, and the rest are matched to your other guides by name (hold OK on the list's heading to turn that off).
- **Send a guide file** (.xml or .xml.gz) from your phone, using the QR code page.
- **Add from your phone:** scan the QR code in **Settings → Live TV** and fill in playlists, logins and guides on your phone.
- **Xtream Codes logins:**
  - **Pick what to include:** TV channels, movies & series, or both.
  - **Stream format:** Auto, TS or HLS. M3U link playlists have it too, including Dispatcharr.
  - **Account details:** expiry date, status and connections in use, with a warning before it runs out.
- **Smart guide matching:** real listings always beat "Programming" placeholders. Fine-tune any channel with **Assign EPG**.
- **Catch-up:**
  - **Watch past shows** with a seek bar, or **restart what's on now**. Skips land where you aimed, even with providers that are slow to jump.
  - **Follow-on playback:** carries straight on into the next show.
  - **Guide time shift** and **Catch-up time shift** (up to 24 hours) for providers that are off.
- **Group duplicate channels** (**Settings → Live TV → Groups**): when several playlists carry the same channel, the guide shows it once and the other copies become its backups. Different channels like ESPN2, time-shifted feeds and local stations keep their own rows. With **Channel Checks** on, the app checks which copy works and plays that one first.
- **Backup channels:** a button on the info bar lists the other copies of the channel you're watching, hidden ones included, so you can switch when one is having trouble. Copies match even when the name has a sound layout like 5.1. **Channel Order** (Settings → Live TV → Playback, Sports settings, a game page's **Sort channels** button, or the play bar's gear) groups the list by playlist, add-on or quality, in the order you pick, with preferred channel groups to break ties. Sports uses the same order for a game's channels, for the channel it tunes by itself, and for which channels a game keeps when it has many.
- **DNS:** System (your network's normal lookup), Cloudflare or Google, for when channels say your provider's server can't be found or your internet company blocks IPTV. On System, the app tries Cloudflare and Google by itself when it needs to. The VPN takes care of this while it's on.
- **Update now** downloads your playlist again in full, and **deleting a playlist** clears everything it left behind.
- **Include movies & series (On Demand)** switch for M3U playlists, when you add or edit one.
- **Guide user agent:** an optional **User agent** box on each guide. If a guide server turns the app away, the app retries as a media player by itself.
- **Hide Stray Entries:** leaves out odd leftovers some providers put in their playlists, like a single episode in its own group.
- **Channel name editor** (like TiviMate): strip "USA:", "HD", "24/7" and similar from channel names. Prefixes followed by just a space ("USA ESPN") are removed too when a playlist uses them on lots of channels.

### ⏺️ Recordings
- **Record a show, or a whole series,** from the guide or overlay mode. Series recordings skip repeats and episodes you cancelled.
- **Record from the player:** until you stop it, until the show ends, or until a set time. Shows on catch-up channels are saved from catch-up after they end, which is the most reliable way.
- **Recorded, Scheduled and Series tabs** with posters. Scheduled is grouped by day, and Recording Now sits in a strip above the tabs. The round gear opens **Recordings settings**, also under **Settings → Live TV → Recordings**.
- **Save to this device, a USB drive or a network folder.** **Settings → Live TV → Recordings → Save Recordings To** lists each place once: On This Box, USB Drives and Network. Choose what happens when space runs low: stop recording, or delete the oldest.
- **Network folder (NAS or computer):** **Find on Network** searches your home network, you sign in and pick a shared folder. Recordings are one file per show, like "Show - S01E02.ts", that plays in VLC and other apps. Every TV on the same folder shares one library, and the folder follows your Setup Sync. It works with the VPN in Full app mode too.
- **Any folder on a USB drive:** for boxes that don't give the app its own folder on a drive, pick any folder and turn on All files access once.
- **Move To** moves recordings between places. **Delete Recordings After** (3 to 30 days) clears old ones, and **Keep Forever** protects the ones you pick.
- **Fix Match:** hold OK on a recording (or an On Demand title) to search for the right show or movie. A pick covers every recording of that show and syncs.
- **Series:** **Record new episodes only**, and repeating recordings every day, on weekdays or the days you pick.
- **Choose the padding:** how early recordings start and how long they keep going after the show.
- **Recordings carry on with the app closed or the box in standby**, and catch-up saves wait for the connection to come back.
- **Skip commercials (BETA):** under **Settings → Live TV → Recordings**, turn on **Auto-skip commercials** and the TV finds the ad breaks in your finished recordings while nothing is playing or recording. Breaks are marked on the seek bar, and each recording shows how its check is going. During a break a **Skip ad** pop-up appears already highlighted (with **Show Skip commercials button**), so just press OK. Rewind into a skipped break to watch it. The original video is always kept.
  - A computer or NAS can supply its own Comskip EDL file instead: put `News.edl` next to `News.ts`. The [folder helper](tools/detect_recording_commercials.py) can do this with Python 3.9+ and Comskip.
- **Keyword recording:** record every upcoming show on a channel whose title contains a word or phrase, like "college football" on ESPN. Manage it under Series.
- **Rename** a finished recording by holding OK on it.
- **Recording optimization** (Off by default): shrinks finished recordings and catch-up downloads to HEVC while the TV is idle, to save space. Progress and Cancel show in Recordings.
- **One folder per show,** even when some episodes have an extra part in the title ("South Park - City Endings").
- **Recordings row on Home:** add your finished recordings to Home (Reorder Home Catalogs → Add a row → Saved).
- **Watch while it records,** with skipping back and forward.
- **Recordings button (●)** next to the guide's ⚙.
- **Size and details** for every recording: channel, air time, length, size and where it's saved, plus the episode's description (from TMDB when the guide had none).
- **Keeps playing:** a recording that freezes or hits an error picks up from the same spot by itself.

### 🗂️ Channel management
- **Favorite groups:** hold OK on a group and choose **Add to favorite groups**. They sit at the top with a star.
- **Show on Profiles:** choose which profiles see each playlist (with 2 or more profiles).
- **Backup File:** **Settings → Live TV → Backup File** saves your whole setup as one .nptv file, on the TV or with your phone, and restores it.
- **Manage visibility** and **reorder** for channels *and* groups. Move several groups at once.
- **Copy, rename and renumber** channels (tick several to **copy them to a group** at once), **create your own groups,** and **number channels 1, 2, 3…** in each group.
- **Channel numbers from your playlist** are used when it has them.
- **Favorites** and **Recently watched,** with sorting that works everywhere. **Pick favorites** ticks many channels in a group at once.

### 🎞️ On Demand
- **What it is:** movies and series from your Xtream providers, Stalker portals and M3U playlists, with **categories or genres**, **Recently added**, **Search** and **Sort by**. A playlist picker at the top chooses which playlist's titles you see.
- **Tidy View:** one switch in the top bar turns On Demand into a Nuvio-style page:
  - **Trending, Popular and Top Rated** rows, made from your provider's own titles
  - **Genres:** every title sorted into a genre, A to Z
  - **Directors:** with photos and biographies, opening that director's movies
  - the same movie from several playlists shows once, and you pick the copy at Play
  - hold OK on a genre or director to hide it, and bring it back from the Tidy View settings
  - adult titles stay in a PIN-locked **Adult** folder at the end of Genres
- **📥 Downloads:** save a movie or episode to the TV, an SD card or a USB drive and watch it offline. Download from On Demand, or from Home and a title's page (cached debrid torrents too). You see the file size first, your place is saved in Continue Watching, and Downloads has its own spot in the side menu and a **Downloaded** row for Home.
- **Tidier group names:** optionally clean On Demand group names with your Channel Name Cleanup words.
- **Your posters, not the provider's:** posters and details come from your own addons. Matched titles open on Nuvio's normal details page, with watched marks and the usual long-press menu.
- **📡 On Demand** in Nuvio's stream list, with quality, codec and audio badges. Choose where its tab goes, and whether auto-play may pick it.
- **Each title once:** duplicates are merged, and a picker lets you choose the version when there are several. Your provider's copies are listed best quality first, with quality tags.
- **Play Straight from My Provider:** Play skips the source list for titles you opened from On Demand.
- **Adult titles** never appear in Continue watching.
- **Hide Non-English Titles:** under **Settings → Live TV → On Demand**, leaves out titles whose original language isn't English.
- **Continue Watching On Demand:** a Home row for what you were watching.
- **Saved matches:** posters, backdrops and details come back straight away, and titles your addons don't have are looked up on TMDB.

### 🔔 Watching
- **Start in Full Screen:** open the app straight into the last channel you watched.
- **Zap** with Up/Down, type a channel number, or jump to the **last channel**.
- **Pause and rewind live TV**, even on channels without catch-up. Channels show their picture right away while the rewind history saves in the background.
- **Simple Live TV** (**Settings → Live TV → Playback**): OK in full screen opens big Recent Channels rows and an easy-to-read guide.
- **Best quality:** **Settings → Playback → Stream Selection** can auto-play the best source by your **Quality rules**, and sort the list **Best quality first**.
- **Set up for this TV:** the first section of **Settings → Playback** checks your box, screen and sound and suggests settings, each with the reason. **Apply all** and **Undo**.
- **Seek thumbnails:** preview pictures above the seek bar, up to 4K, now filled in sooner. On by default except on low-memory boxes, and you can switch them on or off any time under **Settings → Playback** (they may not work well on lower-end devices).
- **Reminders:** "Remind me" on any upcoming show, with a pop-up and a Watch button.
- **Player menu:** audio, **closed captions**, screen size, **picture shape**, stream info, **sleep timer**, record, find & stream, and watch from the beginning.
- **Your audio choice is remembered for each channel** (a second language, or 5.1 over stereo).
- **Audio sync for each channel:** fix sound that's ahead or behind from the play bar's Audio page, remembered for that channel.
- **Subtitles your way:** size and position for Live TV subtitles, from the play bar's ⚙ › Subtitles.
- **Media controls:** the playing channel shows in Android's media controls and Google Home.
- **⏪ / ⏩ on the remote** skip 30 seconds in catch-up and paused live TV; hold to go faster.
- **On-screen clock** in any corner, if you want one.
- **Smooth playback:**
  - **Keeps the TV awake** while you watch (no screen saver).
  - **Match frame rate** (Off, On start, or On start/stop, as in Nuvio's player) and **audio passthrough** settings.
  - **Adaptive Live TV Buffer** (Settings → Live TV → Playback): builds a 20-second cushion by playing live TV a touch slower, easing off more as the buffer runs low, so channels stall less.
  - **Auto-reconnect,** plus automatic recovery from frozen or stuck streams, with the reason shown when a stream fails. A channel that keeps freezing switches to a backup copy of the same channel.

### 🔒 Parental controls
- **PIN locks:** a PIN that locks any group or category. Adult content locks automatically.
- **Lock Playlist Logins:** under Parental Controls, once a PIN is set. Editing playlists and guides, backups and the network folder then ask for the PIN, and passwords show as dots.

### 🔎 Part of Nuvio, not bolted on
- **In the side menu:** Live TV, Sports, On Demand, Recordings and the Calendar sit in Nuvio's side menu, with their settings inside Nuvio's own Settings.
- **Menu & Features:** turn pages on or off for each profile (including Live TV, Sports, On Demand and Recordings), put the side menu in your order, and put Discover in the menu or inside Search. **How the Menu Looks** adds a line above Live TV and **Shrink the Menu to Fit**.
- **Open the App On:** start straight on Home, Live TV, Sports, the Calendar, On Demand and more.
- **🎮 Remote buttons:** a Settings section where you choose what each button does, for a press or a hold, on every screen, with Undo. App buttons like Netflix, YouTube or music can be used inside Nuvio through the optional **Nuvio button helper** (outside Nuvio they work as normal).
- **Watch Stats** (**Settings → Account**, off by default): what you've watched today, this week and in total, for each profile.
- **Home screen row:** your favorite channels and what's on now, next to Continue watching.
- **Live TV, Sports and On Demand rows:** **Settings → Content & Discovery → Home Screen Rows → Add a row**. Favorites, a playlist group, your own groups, games on now, a movie or series category, or Recently added. They work in every Home layout and keep their place on all your TVs. The **Saved** section adds **Downloaded** and **Recordings** rows.
- **Rows on your TV's home screen:** Live Now in Sports, Favorite Channels and Recently Watched Channels for Google TV, Projectivy and similar launchers, with Wide, Tall or Square cards.
- **One search** for movies, shows, channels and On Demand. Live TV results put the best matches first.
- **Live TV in Nuvio search:**
  - **Your order:** choose which results come first.
  - **Preview behind search:** live channels play in the background while you search.
- **Find & stream in Nuvio:** see a movie in the guide, and stream it through your own addons and debrid. With one clear match it opens the movie or series page straight away.
- **Setup Sync** (or Google Drive sync): your setup on every TV and phone, combined correctly when you use more than one.
- **Settings in order:** Live TV, On Demand, Sports, Calendar and VPN sit together under Playback.

---

## 📥 Installation

### The quick way: Downloader code **6532491**

1. Install **Downloader** (by AFTVnews) from your TV's app store.
2. Open it, type **6532491** in the search or address box, and press **Go**.
3. It downloads the latest **universal** version (works on every device). Press **Install**, allowing installs from unknown sources when asked.

### Or pick the APK for your device

The universal version works everywhere. The device-specific ones are smaller downloads.

1. Open the **[latest release](https://github.com/homelessbrian/NuvioPlusIPTV/releases)**.
2. Download the APK for your device:

   | Device | APK |
   |---|---|
   | Most Google TV / Android TV devices | `arm64-v8a` |
   | Fire TV (all models), older or budget boxes | `armeabi-v7a` |
   | Not sure (works everywhere) | `universal` |

3. Install it with a file manager or **Downloader**, allowing installs from unknown sources when asked.

Requires **Android 7.0 or newer** (Fire OS 6 or later). It installs **alongside** the official Nuvio app.

**On a phone or tablet?** Get **[Nuvio + IPTV Mobile](https://github.com/homelessbrian/NuvioPlusIPTV-Mobile/releases)** instead.

**Updating:** updates appear **inside the app**. Each new Nuvio release is followed by a matching Nuvio + IPTV version (currently based on Nuvio 1.2.0-beta.4).

---

## 🚀 Getting started

1. Open **Settings → Live TV**.
2. Choose **Add M3U Playlist**, **Add Xtream Codes Login** or **Add Stalker / Ministra Portal** (or **Add from your phone** to type it there). For Xtream, pick **Include TV channels** and/or **Include movies & series**.
3. Paste your provider's guide link when you add the playlist, or **Add EPG Source** for an extra TV guide.
4. Open **Live TV**, **On Demand** or **Sports** from the side menu. The first load can take a minute on big providers; a small progress bubble shows what's happening.
5. Optional, all in **Settings → Live TV**:
   - choose the page the app opens on (**Settings → Menu & Features → Open the App On**)
   - turn on the **home screen row**
   - choose where recordings are saved under **Recordings**
   - set a parental **PIN**
   - turn on **Setup Sync** (signed in to Nuvio)
   - import a WireGuard or OpenVPN profile under **Settings → VPN** if you want your playback protected
6. In **Sports**, press **✎ Follow Teams & Leagues** to pick your teams. Set your region and reminders under **Settings → Sports**.
7. Open **Calendar** and ring the bell on the shows you watch.

---

## 🎮 Remote controls

Every button for the guide, full screen, Sports, the Calendar, On Demand and Recordings: see **[CONTROLS.md](CONTROLS.md)**. To change what a button does, open **Remote buttons** in Settings.

---

## 🐞 Bug Reports, Feature Requests & League Requests

**All bug reports, feature requests, league requests and questions go on our [Discord](https://discord.gg/QjrhNt3pK5), in the #support channel.** Have a quick look there first, in case someone has already asked.

When you report a problem, please include:
- **What happened,** and what you expected instead
- **Your device** (for example Fire TV Stick 4K or Ugoos AM9 Pro) and the app version from **Settings → About**
- **If the app crashes:** scan the QR code on the crash screen with your phone, tap **Download full report (.txt)** and attach the file
- **If something doesn't load** (a playlist, the guide or catch-up): open **Settings → Live TV → Help → Start-Up Report**, scan its QR code and attach the report the same way. Usernames and passwords are hidden in it
- **If something in Sports or the Calendar is wrong:** which game or show, and which channel you expected
- **For a league request:** the league's name and country, and a channel in your guide that shows its games

Problems with Nuvio's movies, shows, addons or accounts that also happen in the official app belong with [Nuvio](https://github.com/NuvioMedia/NuvioTV/issues).

---

## ❓ FAQ

<details>
<summary><b>Does this include any channels or movies?</b></summary>

No. It only plays what you add yourself: your own playlists, guides, Xtream logins, addons and debrid services.
</details>

<details>
<summary><b>I don't see On Demand.</b></summary>

Turn on movies & series for your Xtream login under **Settings → Live TV → On Demand**. M3U playlists that include movies and series get On Demand too. On Demand appears in the side menu once the first import finishes.
</details>

<details>
<summary><b>Channels say the server can't be found.</b></summary>

Some internet companies block IPTV servers. Open **Settings → Live TV → DNS** and choose **Cloudflare** or **Google**.
</details>

<details>
<summary><b>Sports shows the wrong channel for a game, or none at all.</b></summary>

Open the game and press **Fix channel → Find Channels** to search your current guide and playlist for that game again. If you already know the channel, choose **Pick the right channel** and save it for this game, its network or a team. **MAYBE** means the app was unsure. A channel whose guide lists the game is marked **SHOWING IT**.
</details>

<details>
<summary><b>I can't find my team or league in Sports.</b></summary>

Search for it in **✎ Follow Teams & Leagues**: search covers every league, not just your region's. If it still isn't there, follow it as a name, and any show in your TV guide with that name in the title appears on My Sports.
</details>

<details>
<summary><b>Why doesn't a league show under Tables?</b></summary>

Tables lists the leagues you follow and your teams' leagues that have a table. Cups and knockout competitions don't have one, and neither do golf, tennis or fights. Turn off **Hide Scores** under **Settings → Sports** to see tables.
</details>

<details>
<summary><b>League Networks doesn't find a channel I have, or picks the wrong one.</b></summary>

It looks for each network by its channel name. If your provider names it differently, press OK on the network's tile (or hold OK if it picked the wrong one) and choose the channel yourself. It's remembered.
</details>

<details>
<summary><b>Where did NFL or NBA go?</b></summary>

Outside the US and Canada they're no longer shown by default. Follow the league (or a team) in **✎ Follow Teams & Leagues** and its games come back.
</details>

<details>
<summary><b>A game lists too many channels from other countries.</b></summary>

Use **🌐 All regions ▾** on the game's page, or **Settings → Sports → Channels From**, to show one region's or language's channels first. Channels whose name doesn't say a region count as "other regions".
</details>

<details>
<summary><b>The Calendar can't find a show in my guide, or picks the wrong channel.</b></summary>

Choose the channel from the episode's Live TV options. It's remembered for that show (or the whole network). Change or forget saved channels in **Settings → Calendar → Saved Channels**.
</details>

<details>
<summary><b>Where do the scores come from?</b></summary>

Scores, schedules, tables, team logos and colors come from ESPN's free public feed. Minor-league and junior hockey come from HockeyTech and Minor League Baseball from MLB's stats service. Non-league football, rugby league, UK ice hockey, Gaelic games, netball, and the wrestling and boxing schedules come from TheSportsDB, and some event dates from sporting-events.org. Sports they don't cover are found in your own TV guide.
</details>

<details>
<summary><b>Some channels show "Programming" or the wrong listings.</b></summary>

Long-press the channel and choose **Assign EPG**. Press Left to search, or pick a TV guide from the buttons at the top. If every channel is off by the same amount, use **Guide time shift**.
</details>

<details>
<summary><b>Catch-up plays the wrong show (an hour or more off).</b></summary>

Run **Update now** on that playlist once, so the app learns your provider's time zone. If it's still off, set **Catch-Up Time Shift** under **Settings → Live TV → Watching**.
</details>

<details>
<summary><b>A channel looks stretched or squashed.</b></summary>

Long-press OK while it's playing and choose **Picture shape**. Try **Use real size**; the app remembers it for that channel. **Screen size** in the same menu changes how the picture fills the screen on every channel.
</details>

<details>
<summary><b>My USB drive doesn't show up for recordings.</b></summary>

Open **Save Recordings To** under **Settings → Live TV → Recordings**. Drives the app can't use are listed with the reason, usually that the drive is formatted as NTFS (read-only on most TV boxes) or isn't set up as storage yet. **Drive Not Listed?** in the same list explains what to do.
</details>

<details>
<summary><b>How do I skip commercials in recordings?</b></summary>

Turn on **Auto-skip commercials** under **Settings → Live TV → Recordings**. The TV checks finished recordings when nothing is playing or recording, so new ones are ready a little while after they finish. It's still in BETA and won't catch every break. For an older recording, choose **Detect commercial breaks** in its menu.
</details>

<details>
<summary><b>How do I add a channel list from an add-on?</b></summary>

Open **Settings → Live TV**, choose **Add channels from an add-on**, and pick the add-on's list. It shows up in the guide as its own playlist.
</details>

<details>
<summary><b>Will recordings work if I close the app or turn the TV off?</b></summary>

Yes, as long as the box is in standby and not fully powered off or unplugged. Shows on catch-up channels are saved from catch-up after they end, and they're retried when the connection comes back.
</details>

<details>
<summary><b>Sound cuts out or stops on Fire TV with Echo speakers.</b></summary>

Turn off **Audio passthrough** under **Settings → Live TV → Watching**.
</details>

<details>
<summary><b>How do I use the VPN?</b></summary>

Open **Settings → VPN**, import the WireGuard config or OpenVPN profile your provider gives you, and pick how much to protect: HTTP streams only, HTTP + HTTPS, or the full app. If the profile asks for a username and password, enter them when prompted.
</details>

<details>
<summary><b>Which VPN files work?</b></summary>

WireGuard configs and OpenVPN profiles that contain everything in one file (the certificates inside it, not separate files). Profiles that need extra files, scripts or interactive login aren't supported yet.
</details>

<details>
<summary><b>What does Nuvio Account Sync store, and where?</b></summary>

Your Live TV setup (playlists, guides, logins, favorites and settings), encrypted, linked to your Nuvio account and kept only to copy it between your devices. It's stored on the app's own sync service, not on Nuvio's servers. **Delete Saved Setup** removes it at any time. It works only with the official Nuvio server. See the [privacy policy](https://homelessbrian.github.io/privacy.html).
</details>

<details>
<summary><b>My setup didn't come over to my other TV or phone.</b></summary>

Make sure both are signed in to the same Nuvio account and **Setup Sync** is on in **Settings → Live TV**, then press **Sync Now**.
</details>

<details>
<summary><b>What does Google Drive sync store, and where?</b></summary>

Your Live TV setup, in a private app folder in your own Google Drive that only this app can see. See the [privacy policy](https://homelessbrian.github.io/privacy.html).
</details>

---

## ☕ Support the project

Nuvio + IPTV is free. If it's made your TV better and you'd like to say thanks, you can buy me a coffee on **[Ko-fi](https://ko-fi.com/homelessbrian)**. It's completely optional, and every bit helps keep updates coming.

[![Support me on Ko-fi](https://img.shields.io/badge/Buy%20me%20a%20coffee-Ko--fi-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/homelessbrian)

---

## 🙏 Credits

- **[Erik Kaashoek and the Comskip contributors](https://github.com/erikkaashoek/Comskip)** develop the detector used for on-device recording analysis and external EDL files. The detector uses [Argtable3](https://github.com/argtable/argtable3) and the [FFmpeg](https://ffmpeg.org/) libraries shipped with Nuvio’s player.

- **🙌 [ghbarker](https://github.com/ghbarker): a huge thank you.** He built the **built-in VPN** (WireGuard and OpenVPN playback protection), **Multiview** and **Stalker / Ministra portals**, and contributed them to this project, along with a lot of speed work. He also made the original [phone port](https://github.com/ghbarker/NuvioMobile-IPTV) that the phone app is built on.
- **[Nuvio](https://github.com/NuvioMedia/NuvioTV)** by the NuvioMedia team: Nuvio + IPTV is built on their work and follows their releases.
- Guide and overlay design inspired by **TiviMate**.
- **[Nuvio Arc](https://github.com/Ysosrs123)** by Ysosrs123: thanks for the ideas behind best-quality source sorting and auto-play, "Set up for this TV" and fast seek thumbnails.
- Channel logo libraries from **[iptv-org](https://github.com/iptv-org)** and **[tv-logos](https://github.com/tv-logo/tv-logos)**.
- Sports data from **ESPN**'s public feed, **[TheSportsDB](https://www.thesportsdb.com)**, **HockeyTech**, **MLB**'s stats service and **sporting-events.org**. Show schedules from **[TVmaze](https://www.tvmaze.com)**, and pictures and logos from **[TMDB](https://www.themoviedb.org)**. Nuvio + IPTV isn't affiliated with any of them, and team and league names and logos belong to their owners.
- Built with Kotlin, Jetpack Compose, TV Material 3 and Media3 / ExoPlayer.

Nuvio + IPTV is an unofficial fork and is **not affiliated with or endorsed by NuvioMedia or TiviMate**. Please report issues on our [Discord](https://discord.gg/QjrhNt3pK5), not to the Nuvio team.

## ⚖️ Legal

This app is a client-side player. It does not host, store or distribute any media, and it ships with no channels, playlists or content sources. Only use sources you own or are authorized to access. See Nuvio's [legal and DMCA information](https://github.com/NuvioMedia/NuvioTV#legal--dmca), which applies here as well.

Licensed under the **GNU General Public License v3.0**, like upstream Nuvio. See [LICENSE](LICENSE).
