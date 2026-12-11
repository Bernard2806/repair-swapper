package de.tobi1craft.repairswapper;

import java.lang.reflect.Method;
import java.util.Set;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.inventory.InventoryMenu;

/**
 * Optional, reflection based compatibility with Inventory Profiles Next.
 *
 * <p>Repair Swapper has no compile or runtime dependency on IPN. Every integration point is resolved
 * lazily and shared between calls, and a failure disables only the affected integration instead of
 * breaking the mod.</p>
 */
public final class InventoryProfilesNextCompat {

    private static final String IPN_MOD_ID = "inventoryprofilesnext";
    private static final String AUTO_REFILL_HANDLER_CLASS = "org.anti_ad.mc.ipnext.event.autorefill.AutoRefillHandler";
    private static final String FEATURES_CLASS = "org.anti_ad.mc.ipnext.config.Features";
    private static final String LOCKED_SLOT_KEEPER_CLASS = "org.anti_ad.mc.ipnext.event.LockedSlotKeeper";
    private static final String LOCK_SLOTS_HANDLER_CLASS = "org.anti_ad.mc.ipnext.event.LockSlotsHandler";

    private static final boolean IPN_LOADED = FabricLoader.getInstance().isModLoaded(IPN_MOD_ID);

    private static boolean autoRefillResolved;
    private static boolean autoRefillUnavailable;
    private static Object autoRefillHandler;
    private static Method getProfilesSwappedItems;

    private static boolean autoRefillFeatureResolved;
    private static boolean autoRefillFeatureUnavailable;
    private static Object features;
    private static Method getEnableAutoRefill;
    private static Method getBooleanValue;

    private static boolean lockedSlotKeeperResolved;
    private static boolean lockedSlotKeeperUnavailable;
    private static Object lockedSlotKeeper;
    private static Method lockedSlotKeeperInit;

    private static boolean lockSlotsHandlerResolved;
    private static boolean lockSlotsHandlerUnavailable;
    private static Object lockSlotsHandler;
    private static Method isSlotLockedMethod;

    private InventoryProfilesNextCompat() {
    }

    /**
     * Marks the offhand as swapped so IPN's AutoRefill leaves the item being repaired in place.
     */
    public static void suppressOffhandRefill() {
        notifyBeforeOffhandSwap(-1);
    }

    /**
     * Marks the offhand, and optionally the selected main hand slot, as swapped by IPN's AutoRefill.
     *
     * @param selectedMainHandMenuSlot the main hand menu slot, or -1 when the swap does not involve it
     */
    public static void notifyBeforeOffhandSwap(int selectedMainHandMenuSlot) {
        if (!IPN_LOADED || !isAutoRefillEnabled()) return;
        Set<Integer> swappedItems = getProfilesSwappedItems();
        if (swappedItems == null) return;
        addSwappedItem(swappedItems, InventoryMenu.SHIELD_SLOT);
        if (selectedMainHandMenuSlot >= 0) addSwappedItem(swappedItems, selectedMainHandMenuSlot);
    }

    /**
     * Lets IPN rescan locked and hotbar slots after Repair Swapper changed the inventory.
     */
    public static void notifyAfterInventorySwap() {
        if (!IPN_LOADED || lockedSlotKeeperUnavailable) return;
        if (!lockedSlotKeeperResolved) {
            lockedSlotKeeperResolved = true;
            try {
                Class<?> keeperClass = loadClass(LOCKED_SLOT_KEEPER_CLASS);
                lockedSlotKeeper = keeperClass.getField("INSTANCE").get(null);
                lockedSlotKeeperInit = keeperClass.getMethod("init");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                lockedSlotKeeperUnavailable = true;
                warn("could not access LockedSlotKeeper, skipping its rescan", e);
                return;
            }
        }
        try {
            lockedSlotKeeperInit.invoke(lockedSlotKeeper);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            lockedSlotKeeperUnavailable = true;
            warn("LockedSlotKeeper.init() failed, skipping its rescan", e);
        }
    }

    /**
     * @return whether IPN considers the main inventory slot locked, or {@code false} when IPN is unavailable
     */
    public static boolean isSlotLocked(int inventorySlot) {
        if (!IPN_LOADED || lockSlotsHandlerUnavailable) return false;
        if (!lockSlotsHandlerResolved) {
            lockSlotsHandlerResolved = true;
            try {
                Class<?> handlerClass = loadClass(LOCK_SLOTS_HANDLER_CLASS);
                lockSlotsHandler = handlerClass.getField("INSTANCE").get(null);
                isSlotLockedMethod = handlerClass.getMethod("isSlotLocked", int.class);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                lockSlotsHandlerUnavailable = true;
                warn("could not access LockSlotsHandler, treating all slots as unlocked", e);
                return false;
            }
        }
        try {
            Object value = isSlotLockedMethod.invoke(lockSlotsHandler, inventorySlot);
            return value instanceof Boolean locked && locked;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            lockSlotsHandlerUnavailable = true;
            warn("LockSlotsHandler.isSlotLocked() failed, treating all slots as unlocked", e);
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static Set<Integer> getProfilesSwappedItems() {
        if (autoRefillUnavailable) return null;
        if (!autoRefillResolved) {
            autoRefillResolved = true;
            try {
                Class<?> handlerClass = loadClass(AUTO_REFILL_HANDLER_CLASS);
                autoRefillHandler = handlerClass.getField("INSTANCE").get(null);
                getProfilesSwappedItems = handlerClass.getMethod("getProfilesSwappedItems");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                failAutoRefill("could not access AutoRefillHandler", e);
                return null;
            }
        }
        try {
            Object value = getProfilesSwappedItems.invoke(autoRefillHandler);
            if (value instanceof Set<?>) return (Set<Integer>) value;
            failAutoRefill("AutoRefillHandler.getProfilesSwappedItems() did not return a Set", null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failAutoRefill("AutoRefillHandler.getProfilesSwappedItems() failed", e);
        }
        return null;
    }

    private static void addSwappedItem(Set<Integer> swappedItems, int slot) {
        try {
            swappedItems.add(slot);
        } catch (RuntimeException e) {
            failAutoRefill("could not add slot " + slot + " to AutoRefillHandler.getProfilesSwappedItems()", e);
        }
    }

    private static boolean isAutoRefillEnabled() {
        // If the setting cannot be read, assume AutoRefill is enabled and stay on the safe side
        if (autoRefillFeatureUnavailable) return true;
        if (!autoRefillFeatureResolved) {
            autoRefillFeatureResolved = true;
            try {
                Class<?> featuresClass = loadClass(FEATURES_CLASS);
                features = featuresClass.getField("INSTANCE").get(null);
                getEnableAutoRefill = featuresClass.getMethod("getENABLE_AUTO_REFILL");
                Object option = getEnableAutoRefill.invoke(features);
                if (option == null) return true;
                getBooleanValue = option.getClass().getMethod("getBooleanValue");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                autoRefillFeatureUnavailable = true;
                warn("could not read Features.ENABLE_AUTO_REFILL, assuming AutoRefill is enabled", e);
                return true;
            }
        }
        try {
            Object option = getEnableAutoRefill.invoke(features);
            if (option == null) return true;
            Object value = getBooleanValue.invoke(option);
            return !(value instanceof Boolean enabled) || enabled;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            autoRefillFeatureUnavailable = true;
            warn("could not read Features.ENABLE_AUTO_REFILL, assuming AutoRefill is enabled", e);
            return true;
        }
    }

    private static void failAutoRefill(String message, Throwable error) {
        if (autoRefillUnavailable) return;
        autoRefillUnavailable = true;
        warn(message, error);
    }

    private static Class<?> loadClass(String name) throws ClassNotFoundException {
        return Class.forName(name, true, InventoryProfilesNextCompat.class.getClassLoader());
    }

    private static void warn(String message, Throwable error) {
        String text = "Inventory Profiles Next compatibility: " + message;
        if (error == null) RepairSwapperClient.LOGGER.warn(text);
        else RepairSwapperClient.LOGGER.warn(text, error);
    }
}
