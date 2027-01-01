package com.climatesync.compat.coldsweat;

import com.climatesync.ClimateSync;
import com.momosoftworks.coldsweat.api.event.core.init.DefaultTempModifiersEvent;
import com.momosoftworks.coldsweat.api.event.core.registry.TempModifierRegisterEvent;
import com.momosoftworks.coldsweat.api.util.Temperature;
import com.momosoftworks.coldsweat.api.util.placement.Matcher;
import com.momosoftworks.coldsweat.api.util.placement.Placement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Registers {@link ClimateSyncTempModifier} on the official Cold Sweat modifier event.
 * <p>
 * Only loaded after {@code CompatState.hasColdSweat()} returned {@code true}. The listener runs
 * with {@code LOWEST} priority, i.e. after Cold Sweat's own {@code defineDefaultModifiers}
 * ({@code HIGHEST}) and after Create: Atmospherics' {@code ClimateTempModifier}
 * ({@code NORMAL}). The modifier is added with {@code Placement.FIRST} and
 * {@code Matcher.SAME_CLASS} so it is never duplicated and sits before the remaining additive
 * modifiers.
 */
public final class ColdSweatModifierRegistration {
    /** Registry key of {@link ClimateSyncTempModifier} in Cold Sweat's {@code TempModifierRegistry}. */
    private static final ResourceLocation MODIFIER_ID =
            ResourceLocation.fromNamespaceAndPath(ClimateSync.MODID, "climate_sync");

    private ColdSweatModifierRegistration() {
    }

    public static void register() {
        // Cold Sweat 2.4.5+ builds its TempModifierRegistry from TempModifierRegisterEvent
        // (fired on the game bus during world load on the server and on client login).
        // TempModifier.CODEC writes the registry key as the "type" field; a modifier that is
        // not registered has no key, so the first modifier sync or entity save fails with an NPE.
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, TempModifierRegisterEvent.class,
                ColdSweatModifierRegistration::onRegisterModifiers);

        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, false, DefaultTempModifiersEvent.class,
                ColdSweatModifierRegistration::onDefaultModifiers);
    }

    private static void onRegisterModifiers(TempModifierRegisterEvent event) {
        event.register(MODIFIER_ID, ClimateSyncTempModifier::new);
    }

    private static void onDefaultModifiers(DefaultTempModifiersEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity == null) {
            return;
        }
        if (!ClimateSyncTempModifier.isActive(entity, Temperature.Trait.WORLD)) {
            return;
        }
        event.addModifier(
                Temperature.Trait.WORLD,
                new ClimateSyncTempModifier().tickRate(20),
                Placement.FIRST.noDuplicates(Matcher.SAME_CLASS));
    }
}
