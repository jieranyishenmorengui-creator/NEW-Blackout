package kassuk.addon.blackout.modules.enchantment;

import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKey;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public enum AutoEnchantmentType {
    SilkPickaxe(Items.DIAMOND_PICKAXE, Enchantments.EFFICIENCY, Enchantments.UNBREAKING, Enchantments.MENDING, Enchantments.SILK_TOUCH, null),
    FortunePickaxe(Items.DIAMOND_PICKAXE, Enchantments.FORTUNE, Enchantments.UNBREAKING, Enchantments.MENDING, Enchantments.EFFICIENCY, null),
    SilkShovel(Items.DIAMOND_SHOVEL, Enchantments.EFFICIENCY, Enchantments.UNBREAKING, Enchantments.MENDING, null, null),
    Sword(Items.DIAMOND_SWORD, Enchantments.SWEEPING_EDGE, Enchantments.LOOTING, Enchantments.UNBREAKING, Enchantments.SHARPNESS, Enchantments.MENDING, Enchantments.KNOCKBACK, Enchantments.FIRE_ASPECT),
    PvPSword(Items.DIAMOND_SWORD, Enchantments.SWEEPING_EDGE, Enchantments.LOOTING, Enchantments.SHARPNESS, Enchantments.FIRE_ASPECT, Enchantments.UNBREAKING, Enchantments.KNOCKBACK, Enchantments.MENDING),
    Helmet(Items.DIAMOND_HELMET, Enchantments.RESPIRATION, Enchantments.PROTECTION, Enchantments.AQUA_AFFINITY, Enchantments.UNBREAKING, Enchantments.MENDING),
    Chestplate(Items.DIAMOND_CHESTPLATE, Enchantments.PROTECTION, Enchantments.UNBREAKING, Enchantments.MENDING, null, null),
    Leggings(Items.DIAMOND_LEGGINGS, Enchantments.PROTECTION, Enchantments.UNBREAKING, Enchantments.MENDING, null, null),
    PvPLeggings(Items.DIAMOND_LEGGINGS, Enchantments.BLAST_PROTECTION, Enchantments.UNBREAKING, Enchantments.MENDING, null, null),
    Boots(Items.DIAMOND_BOOTS, Enchantments.DEPTH_STRIDER, Enchantments.PROTECTION, Enchantments.UNBREAKING, Enchantments.FEATHER_FALLING, Enchantments.MENDING),
    Trident(Items.TRIDENT, Enchantments.IMPALING, Enchantments.RIPTIDE, Enchantments.MENDING, Enchantments.UNBREAKING, null),
    FlintAndSteel(Items.FLINT_AND_STEEL, Enchantments.UNBREAKING, Enchantments.MENDING, null, null, null),
    Shield(Items.SHIELD, Enchantments.UNBREAKING, Enchantments.MENDING, null, null, null),
    CarrotOnAStick(Items.CARROT_ON_A_STICK, Enchantments.UNBREAKING, Enchantments.MENDING, null, null, null),
    WarpedFungusOnAStick(Items.WARPED_FUNGUS_ON_A_STICK, Enchantments.UNBREAKING, Enchantments.MENDING, null, null, null),
    Brush(Items.BRUSH, Enchantments.UNBREAKING, Enchantments.MENDING, null, null, null),
    Elytra(Items.ELYTRA, Enchantments.UNBREAKING, Enchantments.MENDING, null, null, null);

    private final Item item;
    private final RegistryKey<Enchantment> one;
    private final RegistryKey<Enchantment> two;
    private final RegistryKey<Enchantment> three;
    private final RegistryKey<Enchantment> four;
    private final RegistryKey<Enchantment> five;
    private final RegistryKey<Enchantment> six;
    private final RegistryKey<Enchantment> seven;
    private Set<RegistryKey<Enchantment>> all;

    AutoEnchantmentType(Item item, RegistryKey<Enchantment> one, RegistryKey<Enchantment> two, RegistryKey<Enchantment> three, RegistryKey<Enchantment> four, RegistryKey<Enchantment> five) {
        this(item, one, two, three, four, five, null, null);
    }

    AutoEnchantmentType(Item item, RegistryKey<Enchantment> one, RegistryKey<Enchantment> two, RegistryKey<Enchantment> three, RegistryKey<Enchantment> four, RegistryKey<Enchantment> five, RegistryKey<Enchantment> six, RegistryKey<Enchantment> seven) {
        this.item = item;
        this.one = one;
        this.two = two;
        this.three = three;
        this.four = four;
        this.five = five;
        this.six = six;
        this.seven = seven;
    }

    public Item getItem() {
        return item;
    }

    public RegistryKey<Enchantment> getOne() {
        return one;
    }

    public RegistryKey<Enchantment> getTwo() {
        return two;
    }

    public RegistryKey<Enchantment> getThree() {
        return three;
    }

    public RegistryKey<Enchantment> getFour() {
        return four;
    }

    public RegistryKey<Enchantment> getFive() {
        return five;
    }

    public RegistryKey<Enchantment> getSix() {
        return six;
    }

    public RegistryKey<Enchantment> getSeven() {
        return seven;
    }

    public Set<RegistryKey<Enchantment>> getAll() {
        if (all == null) {
            HashSet<RegistryKey<Enchantment>> set = new HashSet<>();
            addIfNotNull(set, one);
            addIfNotNull(set, two);
            addIfNotNull(set, three);
            addIfNotNull(set, four);
            addIfNotNull(set, five);
            addIfNotNull(set, six);
            addIfNotNull(set, seven);
            all = Collections.unmodifiableSet(set);
        }
        return all;
    }

    // Higher score means the enchantment should be prioritized earlier in the anvil flow.
    public int getPriorityWeight(RegistryKey<Enchantment> key) {
        if (key == null) return 0;

        return switch (this) {
            case Helmet -> weight(key,
                Enchantments.RESPIRATION, 30,
                Enchantments.PROTECTION, 22,
                Enchantments.MENDING, 20,
                Enchantments.UNBREAKING, 14,
                Enchantments.AQUA_AFFINITY, 14
            );
            case Chestplate -> weight(key,
                Enchantments.PROTECTION, 26,
                Enchantments.UNBREAKING, 16,
                Enchantments.MENDING, 16
            );
            case Leggings -> weight(key,
                Enchantments.PROTECTION, 26,
                Enchantments.UNBREAKING, 16,
                Enchantments.MENDING, 16
            );
            case PvPLeggings -> weight(key,
                Enchantments.BLAST_PROTECTION, 26,
                Enchantments.UNBREAKING, 16,
                Enchantments.MENDING, 16
            );
            case Boots -> weight(key,
                Enchantments.DEPTH_STRIDER, 28,
                Enchantments.PROTECTION, 18,
                Enchantments.UNBREAKING, 18,
                Enchantments.FEATHER_FALLING, 14,
                Enchantments.MENDING, 14
            );
            case Sword -> weight(key,
                Enchantments.LOOTING, 30,
                Enchantments.SWEEPING_EDGE, 22,
                Enchantments.UNBREAKING, 22,
                Enchantments.SHARPNESS, 16,
                Enchantments.KNOCKBACK, 14,
                Enchantments.FIRE_ASPECT, 12,
                Enchantments.MENDING, 10
            );
            case PvPSword -> weight(key,
                Enchantments.LOOTING, 30,
                Enchantments.SWEEPING_EDGE, 22,
                Enchantments.UNBREAKING, 22,
                Enchantments.SHARPNESS, 16,
                Enchantments.KNOCKBACK, 14,
                Enchantments.FIRE_ASPECT, 12,
                Enchantments.MENDING, 10
            );
            case SilkPickaxe -> weight(key,
                Enchantments.EFFICIENCY, 26,
                Enchantments.UNBREAKING, 18,
                Enchantments.MENDING, 18,
                Enchantments.SILK_TOUCH, 14
            );
            case FortunePickaxe -> weight(key,
                Enchantments.FORTUNE, 26,
                Enchantments.UNBREAKING, 18,
                Enchantments.MENDING, 18,
                Enchantments.EFFICIENCY, 14
            );
            case SilkShovel -> weight(key,
                Enchantments.EFFICIENCY, 24,
                Enchantments.UNBREAKING, 16,
                Enchantments.MENDING, 16
            );
            case Trident -> weight(key,
                Enchantments.IMPALING, 24,
                Enchantments.RIPTIDE, 20,
                Enchantments.MENDING, 16,
                Enchantments.UNBREAKING, 14
            );
            case FlintAndSteel, Shield, CarrotOnAStick, WarpedFungusOnAStick, Brush, Elytra -> weight(key,
                Enchantments.UNBREAKING, 18,
                Enchantments.MENDING, 18,
                Enchantments.PROTECTION, 0
            );
        };
    }

    // Target levels used by automation completion checks.
    public int getRequiredLevel(RegistryKey<Enchantment> key) {
        if (key == null) return 0;

        if (key == Enchantments.PROTECTION) return 4;
        if (key == Enchantments.BLAST_PROTECTION) return 4;
        if (key == Enchantments.UNBREAKING) return 3;
        if (key == Enchantments.MENDING) return 1;
        if (key == Enchantments.RESPIRATION) return 3;
        if (key == Enchantments.AQUA_AFFINITY) return 1;
        if (key == Enchantments.DEPTH_STRIDER) return 3;
        if (key == Enchantments.FEATHER_FALLING) return 4;
        if (key == Enchantments.SWEEPING_EDGE) return 3;
        if (key == Enchantments.LOOTING) return 3;
        if (key == Enchantments.SHARPNESS) return 5;
        if (key == Enchantments.KNOCKBACK) return 2;
        if (key == Enchantments.FIRE_ASPECT) return 2;
        if (key == Enchantments.EFFICIENCY) return 5;
        if (key == Enchantments.SILK_TOUCH) return 1;
        if (key == Enchantments.FORTUNE) return 3;
        if (key == Enchantments.IMPALING) return 5;
        if (key == Enchantments.RIPTIDE) return 3;
        if (key == Enchantments.CHANNELING) return 1;
        if (key == Enchantments.LOYALTY) return 3;

        return 1;
    }

    private int weight(
        RegistryKey<Enchantment> key,
        RegistryKey<Enchantment> a, int wa,
        RegistryKey<Enchantment> b, int wb,
        RegistryKey<Enchantment> c, int wc,
        RegistryKey<Enchantment> d, int wd,
        RegistryKey<Enchantment> e, int we
    ) {
        if (key == a) return wa;
        if (key == b) return wb;
        if (key == c) return wc;
        if (key == d) return wd;
        if (key == e) return we;
        return 0;
    }

    private int weight(
        RegistryKey<Enchantment> key,
        RegistryKey<Enchantment> a, int wa,
        RegistryKey<Enchantment> b, int wb,
        RegistryKey<Enchantment> c, int wc
    ) {
        if (key == a) return wa;
        if (key == b) return wb;
        if (key == c) return wc;
        return 0;
    }

    private int weight(
        RegistryKey<Enchantment> key,
        RegistryKey<Enchantment> a, int wa,
        RegistryKey<Enchantment> b, int wb,
        RegistryKey<Enchantment> c, int wc,
        RegistryKey<Enchantment> d, int wd
    ) {
        if (key == a) return wa;
        if (key == b) return wb;
        if (key == c) return wc;
        if (key == d) return wd;
        return 0;
    }

    private int weight(
        RegistryKey<Enchantment> key,
        RegistryKey<Enchantment> a, int wa,
        RegistryKey<Enchantment> b, int wb,
        RegistryKey<Enchantment> c, int wc,
        RegistryKey<Enchantment> d, int wd,
        RegistryKey<Enchantment> e, int we,
        RegistryKey<Enchantment> f, int wf,
        RegistryKey<Enchantment> g, int wg
    ) {
        if (key == a) return wa;
        if (key == b) return wb;
        if (key == c) return wc;
        if (key == d) return wd;
        if (key == e) return we;
        if (key == f) return wf;
        if (key == g) return wg;
        return 0;
    }

    private void addIfNotNull(Set<RegistryKey<Enchantment>> set, RegistryKey<Enchantment> key) {
        if (key != null) {
            set.add(key);
        }
    }
}

