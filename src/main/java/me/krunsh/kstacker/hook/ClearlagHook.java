package me.krunsh.kstacker.hook;

import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import me.krunsh.kstacker.KStacker;

/**
 * Hook pour ClearLag
 * Protège les mobs stackés de la suppression
 * Laisse les items être supprimés normalement
 */
public class ClearlagHook implements Listener {

    private final KStacker plugin;
    private boolean enabled = false;
    private boolean protectMobs = true;
    private boolean protectItems = false;

    public ClearlagHook(KStacker plugin) {
        this.plugin = plugin;
        this.protectMobs = plugin.getConfigManager().isClearlagProtectMobs();
        this.protectItems = plugin.getConfigManager().isClearlagProtectItems();
    }

    /**
     * Tente d'initialiser le hook ClearLag
     */
    public boolean init() {
        // Vérifier si ClearLag est présent
        if (!Bukkit.getPluginManager().isPluginEnabled("ClearLag")) {
            plugin.getLogger().info("[ClearLag] Plugin non détecté");
            return false;
        }
        
        try {
            // Chercher la classe EntityRemoveEvent
            Class<?> entityRemoveEventClass = Class.forName("me.minebuilders.clearlag.events.EntityRemoveEvent");
            
            // Vérifier que la méthode removeEntity existe (validation)
            entityRemoveEventClass.getMethod("removeEntity", Entity.class);
            
            // Enregistrer le listener dynamiquement
            registerDynamicListener(entityRemoveEventClass);
            
            enabled = true;
            plugin.getLogger().info("[ClearLag] Hook activé - Protection mobs: " + protectMobs + ", Protection items: " + protectItems);
            return true;
            
        } catch (ClassNotFoundException e) {
            plugin.getLogger().warning("[ClearLag] Classe EntityRemoveEvent non trouvée");
            return false;
        } catch (NoSuchMethodException e) {
            plugin.getLogger().warning("[ClearLag] Méthode removeEntity non trouvée");
            return false;
        } catch (Exception e) {
            plugin.getLogger().warning("[ClearLag] Erreur d'initialisation: " + e.getMessage());
            return false;
        }
    }

    /**
     * Enregistre un listener dynamique pour EntityRemoveEvent
     */
    @SuppressWarnings("unchecked")
    private void registerDynamicListener(Class<?> eventClass) throws Exception {
        // Créer un listener proxy
        Listener listener = new Listener() {};
        
        // Utiliser l'EventExecutor
        Bukkit.getPluginManager().registerEvent(
            (Class<? extends org.bukkit.event.Event>) eventClass,
            listener,
            EventPriority.HIGHEST,
            (l, event) -> handleEntityRemoveEvent(event),
            plugin,
            false
        );
    }

    /**
     * Gère l'event EntityRemoveEvent de ClearLag
     */
    private void handleEntityRemoveEvent(org.bukkit.event.Event event) {
        try {
            // Récupérer la liste des entités
            Method getEntityListMethod = event.getClass().getMethod("getEntityList");
            List<Entity> entities = (List<Entity>) getEntityListMethod.invoke(event);
            
            if (entities == null || entities.isEmpty()) {
                return;
            }
            
            int protectedMobs = 0;
            int protectedItems = 0;
            
            // Itérer et retirer les entités protégées
            Iterator<Entity> iterator = entities.iterator();
            while (iterator.hasNext()) {
                Entity entity = iterator.next();
                
                // Protection des mobs stackés
                if (protectMobs && entity instanceof LivingEntity) {
                    LivingEntity mob = (LivingEntity) entity;
                    
                    if (plugin.getMobStackService().isStacked(mob)) {
                        int count = plugin.getMobStackService().getStackCount(mob);
                        
                        // Protéger seulement si stack > 1
                        if (count > 1) {
                            iterator.remove();
                            protectedMobs++;
                        }
                    }
                }
                
                // Protection des items stackés
                if (protectItems && entity instanceof Item) {
                    Item item = (Item) entity;
                    
                    if (plugin.getItemStackService().isStacked(item)) {
                        long amount = plugin.getItemRegistry().get(item.getUniqueId());
                        
                        // Protéger seulement si stack virtuel
                        if (amount > item.getItemStack().getAmount()) {
                            iterator.remove();
                            protectedItems++;
                        }
                    }
                }
            }
            
            if (protectedMobs > 0 || protectedItems > 0) {
                plugin.debug("[ClearLag] Protégé: " + protectedMobs + " mobs, " + protectedItems + " items");
            }
            
        } catch (Exception e) {
            plugin.debug("[ClearLag] Erreur lors du traitement: " + e.getMessage());
        }
    }

    /**
     * Vérifie si le hook est activé
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Met à jour les paramètres de protection
     */
    public void updateSettings() {
        this.protectMobs = plugin.getConfigManager().isClearlagProtectMobs();
        this.protectItems = plugin.getConfigManager().isClearlagProtectItems();
    }
}
