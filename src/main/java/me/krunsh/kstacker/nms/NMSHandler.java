package me.krunsh.kstacker.nms;

import org.bukkit.entity.LivingEntity;

/**
 * Interface pour les opérations NMS
 * Permet la compatibilité avec différentes versions
 */
public interface NMSHandler {

    /**
     * Désactive l'IA d'un mob
     */
    void disableAI(LivingEntity entity);

    /**
     * Réactive l'IA d'un mob
     */
    void enableAI(LivingEntity entity);

    /**
     * Retire immédiatement une entité temporaire de la vue des joueurs.
     * Le serveur peut encore l'utiliser pour produire un vrai EntityDeathEvent.
     */
    boolean hideTemporaryEntity(LivingEntity entity);

    /**
     * Vérifie si cette version NMS est supportée
     */
    boolean isSupported();

    /**
     * Obtient la version NMS
     */
    String getVersion();
}
