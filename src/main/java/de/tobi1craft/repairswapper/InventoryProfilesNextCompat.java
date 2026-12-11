package de.tobi1craft.repairswapper;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.inventory.InventoryMenu;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;

/**
 * Optional, reflection based compatibility layer for Inventory Profiles Next (IPN).
 *
 * <p>IPN has two features that interfere with the temporary offhand swap of this mod: its auto
 * refill handler watches the offhand and can replace the damaged tool, and its locked slot keeper
 * can move items that are returned to an empty or locked inventory slot. The affected handlers are
 * notified about every swap here.</p>
 *
 * <p>No part of this class requires IPN at compile time or at runtime. Each sub-integration is
 * resolved lazily and independently, and any failure only disables that sub-integration with a
 * single warning, never the whole mod.</p>
 */
public final class InventoryProfilesNextCompat {

    private static final String MOD_ID = "inventoryprofilesnext";
    private static final String AUTO_REFILL_HANDLER_CLASS = "org.anti_ad.mc.ipnext.event.autorefill.AutoRefillHandler";
    private static final String FEATURES_CLASS = "org.anti_ad.mc.ipnext.config.Features";
    private static final String LOCKED_SLOT_KEEPER_CLASS = "org.anti_ad.mc.ipnext.event.LockedSlotKeeper";
    private static final String LOCK_SLOTS_HANDLER_CLASS = "org.anti_ad.mc.ipnext.event.LockSlotsHandler";

    private static final int OFFHAND_MENU_SLOT = InventoryMenu.SHIELD_SLOT;

    private static Boolean modLoaded;

    private static final Hook autoRefillHook = new Hook("AutoRefill", AUTO_REFILL_HANDLER_CLASS);
    private static Method profilesSwappedItemsMethod;

    private static final Hook featuresHook = new Hook("Features", FEATURES_CLASS);
    private static Method enableAutoRefillMethod;
    private static Method booleanValueMethod;

    private static final Hook lockedSlotKeeperHook = new Hook("LockedSlotKeeper", LOCKED_SLOT_KEEPER_CLASS);
    private static Method lockedSlotKeeperInitMethod;

    private static final Hook lockSlotsHandlerHook = new Hook("LockSlotsHandler", LOCK_SLOTS_HANDLER_CLASS);
    private static Method isSlotLockedMethod;

    private InventoryProfilesNextCompat() {
    }

    /**
     * Tells IPN to ignore the next change of the offhand slot, so auto refill does not pull the
     * damaged tool out of the offhand while it is being repaired.
     */
    public static void suppressOffhandRefill() {
        suppressOffhandRefill(-1);
    }

    /**
     * Same as {@link #suppressOffhandRefill()}, but also ignores the main hand slot when it is part
     * of the swap.
     *
     * @param selectedMainHandMenuSlot the {@code InventoryMenu} slot of the selected hotbar slot,
     *                                 or -1 if the main hand is not affected
     */
    public static void notifyBeforeOffhandSwap(int selectedMainHandMenuSlot) {
        suppressOffhandRefill(selectedMainHandMenuSlot);
    }

    /**
     * Makes IPN rescan its locked and empty hotbar slots after the inventory changed, so a returned
     * item is not moved or dropped by {@code LockedSlotKeeper}.
     */
    public static void notifyAfterInventorySwap() {
        if (!isModLoaded() || !resolveLockedSlotKeeper()) return;
        try {
            lockedSlotKeeperInitMethod.invoke(lockedSlotKeeperHook.instance);
        } catch (Throwable t) {
            lockedSlotKeeperHook.fail(t);
        }
    }

    /**
     * @return whether IPN considers the inventory slot locked, always {@code false} when IPN is not
     * available
     */
    public static boolean isSlotLocked(int inventorySlot) {
        if (!isModLoaded() || !resolveLockSlotsHandler()) return false;
        try {
            Object locked = isSlotLockedMethod.invoke(lockSlotsHandlerHook.instance, inventorySlot);
            return locked instanceof Boolean value && value;
        } catch (Throwable t) {
            lockSlotsHandlerHook.fail(t);
            return false;
        }
    }

    private static void suppressOffhandRefill(int selectedMainHandMenuSlot) {
        if (!isModLoaded() || !isAutoRefillEnabled()) return;
        Set<Integer> profilesSwappedItems = getProfilesSwappedItems();
        if (profilesSwappedItems == null) return;
        try {
            profilesSwappedItems.add(OFFHAND_MENU_SLOT);
            if (selectedMainHandMenuSlot >= 0) profilesSwappedItems.add(selectedMainHandMenuSlot);
        } catch (Throwable t) {
            autoRefillHook.fail(t);
        }
    }

    private static boolean isAutoRefillEnabled() {
        // Without a readable feature toggle, assume auto refill is enabled and suppress it
        if (!resolveFeatures()) return true;
        try {
            Object toggle = enableAutoRefillMethod.invoke(featuresHook.instance);
            if (toggle == null) return true;
            Object enabled = booleanValueMethod.invoke(toggle);
            return !(enabled instanceof Boolean value) || value;
        } catch (Throwable t) {
            featuresHook.fail(t);
            return true;
        }
    }

    private static Set<Integer> getProfilesSwappedItems() {
        if (!resolveAutoRefill()) return null;
        try {
            Object swappedItems = profilesSwappedItemsMethod.invoke(autoRefillHook.instance);
            if (swappedItems instanceof Set<?> set) {
                @SuppressWarnings("unchecked")
                Set<Integer> profilesSwappedItems = (Set<Integer>) set;
                return profilesSwappedItems;
            }
            autoRefillHook.fail(new IllegalStateException("getProfilesSwappedItems() returned " + swappedItems));
        } catch (Throwable t) {
            autoRefillHook.fail(t);
        }
        return null;
    }

    private static boolean resolveAutoRefill() {
        if (!autoRefillHook.resolve()) return false;
        if (profilesSwappedItemsMethod == null) {
            try {
                profilesSwappedItemsMethod = requireMethod(autoRefillHook.instance, "getProfilesSwappedItems");
            } catch (Throwable t) {
                autoRefillHook.fail(t);
                return false;
            }
        }
        return true;
    }

    private static boolean resolveFeatures() {
        if (!featuresHook.resolve()) return false;
        if (enableAutoRefillMethod == null || booleanValueMethod == null) {
            try {
                enableAutoRefillMethod = requireMethod(featuresHook.instance.getClass(), "getENABLE_AUTO_REFILL");
                booleanValueMethod = requireMethod(enableAutoRefillMethod.getReturnType(), "getBooleanValue");
            } catch (Throwable t) {
                featuresHook.fail(t);
                return false;
            }
        }
        return true;
    }

    private static boolean resolveLockedSlotKeeper() {
        if (!lockedSlotKeeperHook.resolve()) return false;
        if (lockedSlotKeeperInitMethod == null) {
            try {
                lockedSlotKeeperInitMethod = requireMethod(lockedSlotKeeperHook.instance, "init");
            } catch (Throwable t) {
                lockedSlotKeeperHook.fail(t);
                return false;
            }
        }
        return true;
    }

    private static boolean resolveLockSlotsHandler() {
        if (!lockSlotsHandlerHook.resolve()) return false;
        if (isSlotLockedMethod == null) {
            try {
                isSlotLockedMethod = requireMethod(lockSlotsHandlerHook.instance, "isSlotLocked", int.class);
            } catch (Throwable t) {
                lockSlotsHandlerHook.fail(t);
                return false;
            }
        }
        return true;
    }

    private static Method requireMethod(Object instance, String name, Class<?>... parameterTypes) throws NoSuchMethodException {
        return requireMethod(instance.getClass(), name, parameterTypes);
    }

    private static Method requireMethod(Class<?> type, String name, Class<?>... parameterTypes) throws NoSuchMethodException {
        Method method = findMethod(type, name, parameterTypes);
        if (method == null)
            throw new NoSuchMethodException(type.getName() + "#" + name + "(" + parameterTypes.length + " params)");
        return method;
    }

    private static Method findMethod(Class<?> type, String name, Class<?>... parameterTypes) {
        try {
            return type.getMethod(name, parameterTypes);
        } catch (NoSuchMethodException ignored) {
            // Kotlin objects usually expose public methods directly, superclasses are only a fallback
        }
        for (Class<?> current = type.getSuperclass(); current != null && current != Object.class; current = current.getSuperclass()) {
            try {
                return current.getDeclaredMethod(name, parameterTypes);
            } catch (NoSuchMethodException ignored) {
            }
        }
        return null;
    }

    private static boolean isModLoaded() {
        if (modLoaded == null) {
            try {
                modLoaded = FabricLoader.getInstance().isModLoaded(MOD_ID);
            } catch (Throwable t) {
                modLoaded = Boolean.FALSE;
                RepairSwapperClient.LOGGER.warn("Could not check whether {} is loaded, continuing without its compatibility layer", MOD_ID, t);
            }
        }
        return modLoaded;
    }

    /**
     * Lazily resolved access to one IPN singleton. A failure disables only this hook and logs one
     * warning for the whole session.
     */
    private static final class Hook {

        private final String name;
        private final String className;
        private boolean resolved;
        private boolean usable;
        private boolean warned;
        private Object instance;

        private Hook(String name, String className) {
            this.name = name;
            this.className = className;
        }

        private boolean resolve() {
            if (resolved) return usable;
            resolved = true;
            try {
                Class<?> type = loadClass(className);
                if (type == null) throw new ClassNotFoundException(className);
                Field instanceField = type.getField("INSTANCE");
                instance = instanceField.get(null);
                if (instance == null) throw new IllegalStateException(className + ".INSTANCE is null");
                usable = true;
            } catch (Throwable t) {
                fail(t);
            }
            return usable;
        }

        private void fail(Throwable t) {
            usable = false;
            if (warned) return;
            warned = true;
            RepairSwapperClient.LOGGER.warn("Inventory Profiles Next integration '{}' failed and was disabled", name, t);
        }

        private static Class<?> loadClass(String name) {
            try {
                return Class.forName(name, false, InventoryProfilesNextCompat.class.getClassLoader());
            } catch (Throwable t) {
                return null;
            }
        }
    }
}
