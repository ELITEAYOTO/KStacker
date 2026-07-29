package me.krunsh.kstacker.mob;

import org.bukkit.DyeColor;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Horse;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Ocelot;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Wolf;

/**
 * Capture immuable des attributs d'un mob (age, couleur, taille, profession, etc.)
 * pour pouvoir les recopier sur une autre entite du meme type.
 */
public final class MobSnapshot {

    private final boolean adult;
    private final DyeColor sheepColor;
    private final boolean sheepSheared;
    private final int slimeSize;
    private final Villager.Profession villagerProfession;
    private final Horse.Variant horseVariant;
    private final Horse.Color horseColor;
    private final boolean tamed;
    private final Ocelot.Type ocelotType;

    private MobSnapshot(boolean adult, DyeColor sheepColor, boolean sheepSheared, int slimeSize,
                        Villager.Profession villagerProfession, Horse.Variant horseVariant,
                        Horse.Color horseColor, boolean tamed, Ocelot.Type ocelotType) {
        this.adult = adult;
        this.sheepColor = sheepColor;
        this.sheepSheared = sheepSheared;
        this.slimeSize = slimeSize;
        this.villagerProfession = villagerProfession;
        this.horseVariant = horseVariant;
        this.horseColor = horseColor;
        this.tamed = tamed;
        this.ocelotType = ocelotType;
    }

    public static MobSnapshot capture(LivingEntity mob) {
        boolean adult = !(mob instanceof Ageable) || ((Ageable) mob).isAdult();
        DyeColor sheepColor = (mob instanceof Sheep) ? ((Sheep) mob).getColor() : null;
        boolean sheepSheared = (mob instanceof Sheep) && ((Sheep) mob).isSheared();
        int slimeSize = (mob instanceof Slime) ? ((Slime) mob).getSize() : -1;
        Villager.Profession villagerProfession = (mob instanceof Villager) ? ((Villager) mob).getProfession() : null;
        Horse.Variant horseVariant = (mob instanceof Horse) ? ((Horse) mob).getVariant() : null;
        Horse.Color horseColor = (mob instanceof Horse) ? ((Horse) mob).getColor() : null;
        boolean tamed = false;
        Ocelot.Type ocelotType = null;
        if (mob instanceof Wolf) tamed = ((Wolf) mob).isTamed();
        if (mob instanceof Ocelot) {
            tamed = ((Ocelot) mob).isTamed();
            ocelotType = ((Ocelot) mob).getCatType();
        }
        return new MobSnapshot(adult, sheepColor, sheepSheared, slimeSize,
                villagerProfession, horseVariant, horseColor, tamed, ocelotType);
    }

    public void applyTo(LivingEntity mob) {
        if (mob instanceof Ageable) {
            if (adult) ((Ageable) mob).setAdult(); else ((Ageable) mob).setBaby();
        }
        if (mob instanceof Sheep && sheepColor != null) {
            ((Sheep) mob).setColor(sheepColor);
            ((Sheep) mob).setSheared(sheepSheared);
        }
        if (mob instanceof Slime && slimeSize > 0) {
            ((Slime) mob).setSize(slimeSize);
        }
        if (mob instanceof Villager && villagerProfession != null) {
            ((Villager) mob).setProfession(villagerProfession);
        }
        if (mob instanceof Horse) {
            if (horseVariant != null) ((Horse) mob).setVariant(horseVariant);
            if (horseColor != null) ((Horse) mob).setColor(horseColor);
            ((Horse) mob).setTamed(tamed);
        }
        if (mob instanceof Wolf) {
            ((Wolf) mob).setTamed(tamed);
        }
        if (mob instanceof Ocelot) {
            ((Ocelot) mob).setTamed(tamed);
            if (ocelotType != null) ((Ocelot) mob).setCatType(ocelotType);
        }
    }
}
