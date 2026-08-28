# KStacker V2

KStacker regroupe les items et les mobs sur Volkaria sans perdre leur quantité
logique. Cette branche cible **Minecraft 1.8.8**, **Java 8** et une charge de
500 joueurs avec une marge de conception jusqu'à 700.

## Garanties principales

- un coup normal retire toujours un seul mob, même en sneak ;
- ExtraKill I retire 2 mobs et ExtraKill II en retire 3 ;
- les drops et l'XP correspondent au nombre réellement tué ;
- les quantités d'items suivent l'invariant `avant = inséré + restant` ;
- les files, fusions et restaurations de chunks sont bornées par tick et par
  temps ;
- aucune recherche de fusion ne charge un chunk ;
- WorldGuard est vérifié au bloc exact et échoue fermé ;
- les ponts KHopeSpigot et KSpawner sont optionnels et gardent un fallback
  vanilla lorsqu'ils sont absents ou saturés.

L'architecture et les invariants sont détaillés dans
[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## Compiler sous PowerShell

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-8.0.482.8-hotspot'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
mvn clean verify
```

Le JAR final est créé dans `target/KStacker-2.0.0.jar`.

## Commandes

- `/kstacker stats` : budgets, files, quantités et hooks actifs ;
- `/kstacker reload` : recharge les valeurs, les activations et le pont direct ;
- `/kstacker debug` : active le diagnostic temporaire ;
- `/kstacker clear <items|mobs|all>` : commande destructive réservée aux OP.

## Licence

Code visible publiquement mais propriétaire. Voir [`LICENSE`](LICENSE).
