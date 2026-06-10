# EconomyShopGUI Parser (Fabric 1.21.8)

Un mod client Fabric conçu pour parser les prix d'achat et de vente des items dans les menus d'EconomyShopGUI.

## Utilisation
1. Ouvrez le menu de la boutique sur votre serveur.
2. Naviguez vers la page d'items que vous souhaitez parser.
3. Appuyez sur la touche de parsing (par défaut `O`).
4. Les données s'accumulent. Vous pouvez changer de page et ré-appuyer sur `O`.
5. Les résultats sont sauvegardés dans `.minecraft/eshop_exports/prices.json`.

## Compilation
Assurez-vous d'avoir le JDK 21 installé.
Exécutez la commande suivante dans ce dossier :
- Windows: `gradlew build`
- Linux/Mac: `./gradlew build`

Le mod compilé se trouvera dans le dossier `build/libs/`.
