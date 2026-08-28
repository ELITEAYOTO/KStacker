# Architecture KStacker V2

## Source de vérité

Pour un item au sol, le registre contient la quantité logique totale, représentant
inclus. L'`ItemStack` physique reste à 1 et le NBT persiste la même quantité.
Un transfert d'inventaire est préparé sur un snapshot puis validé avant commit.
Si l'état final diffère du plan, l'inventaire et le représentant sont restaurés.

Pour un mob, le représentant porte le compteur du stack. Une mort normale crée
une entité serveur temporaire invisible afin de conserver les vrais événements,
drops et XP vanilla, puis décrémente exactement le compteur. Sneak n'est jamais
une entrée de la politique de kill. ExtraKill est la seule source d'un
multiplicateur supérieur à 1.

Le masquage de cette entité passe par l'`EntityTracker` 1.8 : le paquet de
destruction n'est envoyé qu'aux clients qui la suivaient, sans parcourir toute
la liste des joueurs connectés à chaque kill.

## Budgets à 500 joueurs

Les spawns d'items et de mobs utilisent deux files distinctes, dédupliquées et
bornées en taille. Chaque file possède également une limite d'inspections et un
budget temps par tick. Les entrées mortes comptent dans le budget afin qu'une
file de tombstones ne puisse pas provoquer un pic.

La fusion périodique parcourt une file circulaire persistante. Les recherches
interrogent uniquement les index spatiaux KStacker et les chunks déjà chargés.
La restauration d'un chunk prend un seul snapshot d'entités et le consomme sur
plusieurs ticks.

En surcharge, KStacker refuse l'optimisation concernée sans supprimer l'entité :
le comportement vanilla reste la reprise sûre.

Les listeners restent enregistrés pendant toute la vie du plugin. Un reload peut
donc activer ou désactiver la création de nouveaux stacks sans redémarrage. Les
représentants déjà persistés restent toujours gérés jusqu'à leur consommation,
ce qui évite toute perte de quantité lors d'une désactivation.

## Intégrations

- **KHopeSpigot** : `SparrowDirectDropAPI`, enregistré par `MethodHandle`, permet
  d'absorber certains drops simples sans créer d'`EntityItem`. Le contrat est
  tout-ou-rien.
- **KSpawner** : `tryAbsorbKSpawnerSpawn` ajoute directement une quantité à un
  représentant compatible. Le spawn normal reste le fallback.
- **Kenchantement** : le NBT `kenchant_extra_kill` vaut le niveau ; la formule
  par défaut est `niveau + 1`.
- **WorldGuard** : réflexion uniquement à l'initialisation et lors d'un cache
  miss ; cache exact monde/bloc, incluant Y. Une erreur runtime interdit la
  fusion à cet emplacement.

## Validation serveur encore nécessaire

Les tests automatisés couvrent l'arithmétique, les limites, les transactions et
les contrats purs. La validation RCON doit encore confirmer sur le serveur de
développement : drops/XP réels, animations invisibles, ClearLag, WorldGuard,
KSpawner direct et le comportement lors d'un reload.
