package kassuk.addon.blackout.utils;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryKey;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class EnchantmentUtils {
    private EnchantmentUtils() {
    }

    public static Set<RegistryKey<Enchantment>> getEnchantments(ItemStack itemStack) {
        if (itemStack == null || itemStack.isEmpty()) {
            return Collections.emptySet();
        }

        Set<RegistryKey<Enchantment>> keys = new HashSet<>();

        ItemEnchantmentsComponent enchantments = itemStack.getEnchantments();
        if (!enchantments.isEmpty()) {
            enchantments.getEnchantments().forEach(entry -> entry.getKey().ifPresent(keys::add));
        }

        ItemEnchantmentsComponent stored = itemStack.getOrDefault(DataComponentTypes.STORED_ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        if (!stored.isEmpty()) {
            stored.getEnchantments().forEach(entry -> entry.getKey().ifPresent(keys::add));
        }

        if (keys.isEmpty()) {
            return Collections.emptySet();
        }

        return keys;
    }

    // Alias kept for easier migration from decompiled modules that use singular naming.
    public static Set<RegistryKey<Enchantment>> getEnchantment(ItemStack itemStack) {
        return getEnchantments(itemStack);
    }

    public static boolean contains(ItemStack itemStack, RegistryKey<Enchantment> enchantment) {
        if (itemStack == null || itemStack.isEmpty() || enchantment == null) {
            return false;
        }

        ItemEnchantmentsComponent enchantments = itemStack.getEnchantments();
        if (enchantments.getEnchantments().stream().anyMatch(entry -> entry.matchesId(enchantment.getValue()))) {
            return true;
        }

        ItemEnchantmentsComponent stored = itemStack.getOrDefault(DataComponentTypes.STORED_ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        return stored.getEnchantments().stream().anyMatch(entry -> entry.matchesId(enchantment.getValue()));
    }

    public static int getLevel(ItemStack itemStack, RegistryKey<Enchantment> enchantment) {
        if (itemStack == null || itemStack.isEmpty() || enchantment == null) {
            return 0;
        }

        ItemEnchantmentsComponent enchantments = itemStack.getEnchantments();
        int directLevel = enchantments.getEnchantments().stream()
            .filter(entry -> entry.matchesId(enchantment.getValue()))
            .mapToInt(enchantments::getLevel)
            .max()
            .orElse(0);

        ItemEnchantmentsComponent stored = itemStack.getOrDefault(DataComponentTypes.STORED_ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        int storedLevel = stored.getEnchantments().stream()
            .filter(entry -> entry.matchesId(enchantment.getValue()))
            .mapToInt(stored::getLevel)
            .max()
            .orElse(0);

        return Math.max(directLevel, storedLevel);
    }

    public static boolean containsAll(Collection<RegistryKey<Enchantment>> required, ItemStack itemStack) {
        return containsAll(required, getEnchantments(itemStack));
    }

    // Alias kept for compatibility with existing helper naming from other clients.
    public static boolean existAll(Collection<RegistryKey<Enchantment>> required, ItemStack itemStack) {
        return containsAll(required, itemStack);
    }

    public static boolean containsAll(Collection<RegistryKey<Enchantment>> required, Set<RegistryKey<Enchantment>> existing) {
        if (required == null || required.isEmpty()) {
            return true;
        }
        if (existing == null || existing.isEmpty()) {
            return false;
        }

        for (RegistryKey<Enchantment> key : required) {
            if (key != null && !existing.contains(key)) {
                return false;
            }
        }

        return true;
    }

    public static boolean existAll(Collection<RegistryKey<Enchantment>> required, Set<RegistryKey<Enchantment>> existing) {
        return containsAll(required, existing);
    }
}
