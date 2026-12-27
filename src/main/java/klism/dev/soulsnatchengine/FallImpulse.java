package klism.dev.soulsnatchengine;

import java.lang.reflect.Field;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;

// Paper 26.4 exposes fall distance but not the vanilla wind-charge launch point or grace timer.
// Let the server use both values in its own landing calculation, including enchantments.
record FallImpulse(double height, int grace) {
    private static final FallImpulse NONE = new FallImpulse(Double.NaN, 0);

    private static Field graceField() throws ReflectiveOperationException {
        Field field = Class.forName("net.minecraft.world.entity.LivingEntity")
                .getDeclaredField("currentImpulseContextResetGraceTime");
        field.setAccessible(true);
        return field;
    }

    private static FallImpulse read(LivingEntity entity) {
        try {
            Object handle = entity.getClass().getMethod("getHandle").invoke(entity);
            Object pos = handle.getClass().getField("currentImpulseImpactPos").get(handle);
            if (pos == null) return NONE;
            return new FallImpulse(pos.getClass().getField("y").getDouble(pos), graceField().getInt(handle));
        } catch (ReflectiveOperationException error) {
            Bukkit.getLogger().warning("Cannot read logout fall impulse: " + error);
            return NONE;
        }
    }

    private void apply(LivingEntity entity) {
        try {
            Object handle = entity.getClass().getMethod("getHandle").invoke(entity);
            Field field = handle.getClass().getField("currentImpulseImpactPos");
            Object pos = Double.isNaN(height) ? null : field.getType()
                    .getConstructor(double.class, double.class, double.class)
                    .newInstance(entity.getX(), height, entity.getZ());
            field.set(handle, pos);
            graceField().setInt(handle, grace);
        } catch (ReflectiveOperationException error) {
            Bukkit.getLogger().warning("Cannot restore logout fall impulse: " + error);
        }
    }

    static void copy(LivingEntity source, LivingEntity target) {
        read(source).apply(target);
    }

    static void launch(LivingEntity entity) {
        new FallImpulse(entity.getY(), 40).apply(entity);
    }

    static void save(LivingEntity entity, ConfigurationSection data, String path) {
        FallImpulse impulse = read(entity);
        if (Double.isNaN(impulse.height)) return;
        data.set(path + ".launchY", impulse.height);
        data.set(path + ".grace", impulse.grace);
    }

    static void restore(LivingEntity entity, ConfigurationSection data, String path) {
        new FallImpulse(data.getDouble(path + ".launchY", Double.NaN), data.getInt(path + ".grace")).apply(entity);
    }
}
