package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;
import kassuk.addon.blackout.modules.enchantment.AutoEnchantmentStep;
import kassuk.addon.blackout.modules.enchantment.AutoEnchantmentType;
import kassuk.addon.blackout.modules.enchantment.AutoEnchantmentXpSource;
import kassuk.addon.blackout.utils.BOInvUtils;
import kassuk.addon.blackout.utils.EnchantmentUtils;
import kassuk.addon.blackout.utils.PlaceData;
import kassuk.addon.blackout.utils.SettingUtils;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.RenameItemC2SPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.screen.AnvilScreenHandler;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.AbstractSignBlock;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class AutoEnchantment extends BlackOutModule {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    public final Setting<AutoEnchantmentXpSource> xpSource = sgGeneral.add(new EnumSetting.Builder<AutoEnchantmentXpSource>()
        .name("XP Source")
        .description("How the module should get missing XP levels.")
        .defaultValue(AutoEnchantmentXpSource.XPBottle)
        .build()
    );

    private final Setting<Integer> anvilRange = sgGeneral.add(new IntSetting.Builder()
        .name("Anvil Range")
        .description("Search range for nearby anvils.")
        .defaultValue(4)
        .range(1, 6)
        .sliderRange(1, 6)
        .build()
    );

    private final Setting<Integer> chestScanRange = sgGeneral.add(new IntSetting.Builder()
        .name("Chest Scan Range")
        .description("启动时扫描带告示牌的箱子范围。")
        .defaultValue(8)
        .range(1, 16)
        .sliderRange(1, 16)
        .build()
    );

    private final Setting<Boolean> debugCn = sgGeneral.add(new BoolSetting.Builder()
        .name("Debug CN")
        .description("在聊天栏输出中文调试流程信息。")
        .defaultValue(false)
        .build()
    );

    public final Setting<Boolean> rename = sgGeneral.add(new BoolSetting.Builder()
        .name("Rename")
        .description("Renames the item in anvil flow.")
        .defaultValue(true)
        .build()
    );

    public final Setting<String> newName = sgGeneral.add(new StringSetting.Builder()
        .name("New Name")
        .description("Target custom name for the crafted item.")
        .defaultValue("BlackOut Crafted")
        .visible(rename::get)
        .build()
    );

    public final Setting<Boolean> onlyRename = sgGeneral.add(new BoolSetting.Builder()
        .name("Only Rename")
        .description("Skips enchanting and only handles renaming.")
        .defaultValue(false)
        .onChanged(v -> {
            if (v) rename.set(true);
        })
        .build()
    );

    public final Setting<AutoEnchantmentType> type = sgGeneral.add(new EnumSetting.Builder<AutoEnchantmentType>()
        .name("Type")
        .description("Preset enchanting profile.")
        .defaultValue(AutoEnchantmentType.SilkPickaxe)
        .visible(() -> !onlyRename.get())
        .build()
    );

    private AutoEnchantmentStep step = AutoEnchantmentStep.None;
    private int waitTicks = 0;
    private int targetSlot = -1;
    private int bookSlot = -1;
    private int secondBookSlot = -1;
    private Item targetItem = Items.AIR;
    private BlockPos anvilPos;
    private boolean combiningBooks = false;
    private final List<BlockPos> materialChests = new ArrayList<>();
    private final List<BlockPos> bookChests = new ArrayList<>();
    private final List<BlockPos> outputChests = new ArrayList<>();
    private final Map<RegistryKey<Enchantment>, List<BlockPos>> keywordBookChests = new HashMap<>();
    private ChestTask chestTask = ChestTask.None;
    private BlockPos chestTaskPos = null;
    private Set<RegistryKey<Enchantment>> neededBookKeys = Set.of();
    private final List<RegistryKey<Enchantment>> pendingBookNeeds = new ArrayList<>();
    private int pendingBookNeedIndex = 0;
    private boolean pausedForBookEmpty = false;
    private int debugLineId = 10_000;

    public AutoEnchantment() {
        super(BlackOut.BLACKOUT, "Auto Enchantment", "Automatically prepares and combines enchantments in an anvil flow.");
    }

    @Override
    public void onActivate() {
        if (rename.get() && StringUtils.isBlank(newName.get())) {
            sendDisableMsg("new name cannot be empty");
            toggle();
            return;
        }

        step = AutoEnchantmentStep.Ready;
        waitTicks = 0;
        targetSlot = -1;
        bookSlot = -1;
        secondBookSlot = -1;
        targetItem = Items.AIR;
        anvilPos = null;
        combiningBooks = false;
        chestTask = ChestTask.None;
        chestTaskPos = null;
        neededBookKeys = Set.of();
        pendingBookNeeds.clear();
        pendingBookNeedIndex = 0;
        pausedForBookEmpty = false;
        scanChestRoles();
        dbg("模块启动，进入准备阶段");
        sendBOInfo("started");
    }

    @Override
    public void onDeactivate() {
        step = AutoEnchantmentStep.None;
        waitTicks = 0;
        targetSlot = -1;
        bookSlot = -1;
        secondBookSlot = -1;
        targetItem = Items.AIR;
        anvilPos = null;
        combiningBooks = false;
        chestTask = ChestTask.None;
        chestTaskPos = null;
        neededBookKeys = Set.of();
        pendingBookNeeds.clear();
        pendingBookNeedIndex = 0;
        pausedForBookEmpty = false;
        dbg("模块关闭，状态已重置");
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        if (step == AutoEnchantmentStep.None) return;

        if (waitTicks > 0) {
            waitTicks--;
            return;
        }

        switch (step) {
            case Ready, Next -> prepareNextWork();
            case UseAnvil -> useAnvil();
            case Level -> handleXp();
            case Close -> closeAndContinue();
            case TakeEquip -> handleTakeEquipChest();
            case TakeBook -> handleTakeBookChest();
            case Put -> handlePutOutputChest();
            default -> finish("done");
        }
    }

    private void setNext(AutoEnchantmentStep next, int delayTicks) {
        step = next;
        waitTicks = Math.max(delayTicks, 0);
    }

    private void prepareNextWork() {
        if (chestTask != ChestTask.None) {
            return;
        }

        if (!onlyRename.get() && tryStartOutputUnload()) {
            return;
        }

        if (onlyRename.get()) {
            targetSlot = mc.player.getInventory().selectedSlot;
            ItemStack selected = mc.player.getInventory().getStack(targetSlot);
            if (selected.isEmpty()) {
                finish("hold an item in main hand");
                return;
            }

            if (rename.get() && hasCustomName(selected, newName.get())) {
                finish("item already renamed");
                return;
            }

            targetItem = selected.getItem();
            bookSlot = -1;
            secondBookSlot = -1;
            combiningBooks = false;
            dbg("仅改名模式，目标槽位=" + targetSlot + "，物品=" + targetItem);
            setNext(AutoEnchantmentStep.UseAnvil, 0);
            return;
        }

        AutoEnchantmentType selectedType = type.get();
        boolean hasIncompleteTarget = hasAnyIncompleteTarget(selectedType);

        // Keep a finished reserve sword in inventory, but still fetch more raw gear to continue automation.
        if (!hasIncompleteTarget && tryStartTakeEquip(selectedType)) {
            return;
        }

        WorkCandidate candidate = findBestWorkCandidate(selectedType);
        if (candidate == null) {
            if (hasIncompleteTarget) {
                if (tryStartTakeBooksForMissing(selectedType)) {
                    return;
                }
                finish("target item found but no matching book level in inventory");
            } else {
                finish("no target item needs enchanting");
            }
            return;
        }

        targetSlot = candidate.targetSlot;
        targetItem = candidate.targetItem;
        bookSlot = candidate.bookSlot;
        secondBookSlot = candidate.secondBookSlot;
        combiningBooks = candidate.combiningBooks;
        dbg("找到目标物品，槽位=" + targetSlot + "，缺失附魔数=" + candidate.missing.size());
        dbg("找到附魔书，槽位=" + bookSlot + "，评分=" + candidate.score);
        if (combiningBooks) dbg("当前执行书本互打，副书槽位=" + secondBookSlot);

        setNext(AutoEnchantmentStep.UseAnvil, 0);
    }

    private void useAnvil() {
        if (!(mc.player.currentScreenHandler instanceof AnvilScreenHandler anvil)) {
            if (!openNearbyAnvil()) {
                finish("no anvil nearby");
            }
            return;
        }

        dbg("已打开铁砧界面，开始处理输入槽");

        ItemStack inputLeft = anvil.getSlot(0).getStack();
        if (inputLeft.isEmpty()) {
            if (!quickMoveInventorySlotToOpenScreen(anvil, targetSlot)) {
                finish("failed to move target item to anvil");
            }
            dbg("已尝试将目标物品移入铁砧左槽");
            setNext(AutoEnchantmentStep.UseAnvil, 1);
            return;
        }

        if (inputLeft.getItem() != targetItem) {
            // Recover gracefully if previous/manual operations left a different item in the anvil.
            if (!anvil.getSlot(0).getStack().isEmpty()) quickMoveScreenSlot(anvil, 0);
            if (!anvil.getSlot(1).getStack().isEmpty()) quickMoveScreenSlot(anvil, 1);
            dbg("铁砧输入槽物品不匹配，已执行清槽并重试");
            setNext(AutoEnchantmentStep.UseAnvil, 2);
            return;
        }

        if (!onlyRename.get() && anvil.getSlot(1).getStack().isEmpty()) {
            int rightSlot = combiningBooks ? secondBookSlot : bookSlot;
            if (!quickMoveInventorySlotToOpenScreen(anvil, rightSlot)) {
                finish("failed to move book to anvil");
                return;
            }
            dbg("已尝试将附魔书移入铁砧右槽");
            setNext(AutoEnchantmentStep.UseAnvil, 1);
            return;
        }

        if (rename.get() && !combiningBooks) {
            ItemStack output = anvil.getSlot(2).getStack();
            if (!output.isEmpty() && !hasCustomName(output, newName.get())) {
                anvil.setNewItemName(newName.get());
                sendPacket(new RenameItemC2SPacket(newName.get()));
                dbg("已发送改名数据包，新名称=" + newName.get());
                setNext(AutoEnchantmentStep.UseAnvil, 1);
                return;
            }
        }

        if (anvil.getSlot(2).getStack().isEmpty()) {
            finish("anvil output is empty (check item/book compatibility)");
            return;
        }

        if (anvil.getLevelCost() > mc.player.experienceLevel) {
            dbg("经验不足，需要等级=" + anvil.getLevelCost() + "，当前=" + mc.player.experienceLevel);
            setNext(AutoEnchantmentStep.Level, 0);
            return;
        }

        quickMoveScreenSlot(anvil, 2);
        dbg("已尝试取出铁砧结果槽物品");
        setNext(AutoEnchantmentStep.Close, 1);
    }

    private void handleXp() {
        if (xpSource.get() != AutoEnchantmentXpSource.XPBottle) {
            finish("KillAura xp source is not implemented yet, switch to XPBottle");
            return;
        }

        Hand hand = mc.player.getMainHandStack().isOf(Items.EXPERIENCE_BOTTLE)
            ? Hand.MAIN_HAND
            : mc.player.getOffHandStack().isOf(Items.EXPERIENCE_BOTTLE) ? Hand.OFF_HAND : null;

        if (hand != null) {
            dbg("使用手上经验瓶补经验，手=" + hand);
            useItem(hand);
            setNext(AutoEnchantmentStep.UseAnvil, 2);
            return;
        }

        FindItemResult result = InvUtils.findInHotbar(Items.EXPERIENCE_BOTTLE);
        if (!result.found()) {
            finish("no XP bottles in hotbar/offhand");
            return;
        }

        InvUtils.swap(result.slot(), true);
        useItem(Hand.MAIN_HAND);
        InvUtils.swapBack();
        dbg("热栏切换经验瓶并已使用，槽位=" + result.slot());
        setNext(AutoEnchantmentStep.UseAnvil, 2);
    }

    private void closeAndContinue() {
        if (mc.player.currentScreenHandler instanceof AnvilScreenHandler) {
            mc.player.closeHandledScreen();
            dbg("已关闭铁砧界面，进入下一轮");
        }
        setNext(AutoEnchantmentStep.Next, 2);
    }

    private void scanChestRoles() {
        materialChests.clear();
        bookChests.clear();
        outputChests.clear();
        keywordBookChests.clear();

        int r = chestScanRange.get();
        BlockPos center = mc.player.getBlockPos();

        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    BlockPos pos = center.add(x, y, z);
                    Block block = mc.world.getBlockState(pos).getBlock();
                    if (!(block instanceof ChestBlock)) continue;

                    ChestRole role = detectChestRole(pos);
                    if (role == ChestRole.None) continue;

                    switch (role) {
                        case Material -> materialChests.add(pos);
                        case Book -> {
                            bookChests.add(pos);
                            Set<RegistryKey<Enchantment>> keys = detectBookKeywords(pos);
                            for (RegistryKey<Enchantment> key : keys) {
                                keywordBookChests.computeIfAbsent(key, k -> new ArrayList<>()).add(pos);
                            }
                        }
                        case Output -> outputChests.add(pos);
                    }
                }
            }
        }

        dbg("扫描完成: 材料箱=" + materialChests.size() + " 附魔书箱=" + bookChests.size() + " 成品箱=" + outputChests.size());
    }

    private ChestRole detectChestRole(BlockPos chestPos) {
        for (Direction direction : Direction.values()) {
            BlockPos signPos = chestPos.offset(direction);
            Block signBlock = mc.world.getBlockState(signPos).getBlock();
            if (!(signBlock instanceof AbstractSignBlock)) continue;

            BlockEntity be = mc.world.getBlockEntity(signPos);
            if (!(be instanceof SignBlockEntity sign)) continue;

            String text = readSignText(sign);
            if (text.isEmpty()) continue;

            String normalized = text.replace(" ", "").toLowerCase();
            if (normalized.contains("装备成品") || normalized.contains("成品") || normalized.contains("卸货")) {
                return ChestRole.Output;
            }
            if (normalized.contains("附魔书") || normalized.contains("书箱") || normalized.contains("book")) {
                return ChestRole.Book;
            }
            if (containsEnchantKeyword(normalized)) {
                return ChestRole.Book;
            }
            if (normalized.contains("装备原材料") || normalized.contains("原材料") || normalized.contains("材料")) {
                return ChestRole.Material;
            }
        }

        return ChestRole.None;
    }

    private String readSignText(SignBlockEntity sign) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            sb.append(sign.getFrontText().getMessage(i, false).getString());
            sb.append(' ');
            sb.append(sign.getBackText().getMessage(i, false).getString());
            sb.append(' ');
        }
        return sb.toString().trim();
    }

    private Set<RegistryKey<Enchantment>> detectBookKeywords(BlockPos chestPos) {
        HashSet<RegistryKey<Enchantment>> out = new HashSet<>();
        for (Direction direction : Direction.values()) {
            BlockPos signPos = chestPos.offset(direction);
            Block signBlock = mc.world.getBlockState(signPos).getBlock();
            if (!(signBlock instanceof AbstractSignBlock)) continue;

            BlockEntity be = mc.world.getBlockEntity(signPos);
            if (!(be instanceof SignBlockEntity sign)) continue;

            String normalized = readSignText(sign).replace(" ", "").toLowerCase();
            for (RegistryKey<Enchantment> key : type.get().getAll()) {
                String keyword = getEnchantKeyword(key).replace(" ", "").toLowerCase();
                if (normalized.contains(keyword)) {
                    out.add(key);
                }
            }
        }
        return out;
    }

    private boolean containsEnchantKeyword(String normalizedText) {
        for (RegistryKey<Enchantment> key : type.get().getAll()) {
            String keyword = getEnchantKeyword(key).replace(" ", "").toLowerCase();
            if (normalizedText.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasAnyTypeItemInInventory(AutoEnchantmentType selectedType) {
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!stack.isEmpty() && matchesTypeItem(selectedType, stack.getItem())) {
                return true;
            }
        }
        return false;
    }

    private boolean tryStartTakeEquip(AutoEnchantmentType selectedType) {
        if (materialChests.isEmpty()) {
            dbg("没有配置材料箱，无法自动补装备");
            return false;
        }

        chestTask = ChestTask.TakeEquip;
        chestTaskPos = findNearest(materialChests);
        setNext(AutoEnchantmentStep.TakeEquip, 0);
        dbg("开始从材料箱补装备，目标=" + chestTaskPos + "，类型=" + selectedType);
        return chestTaskPos != null;
    }

    private boolean tryStartTakeBooksForMissing(AutoEnchantmentType selectedType) {
        if (bookChests.isEmpty()) {
            dbg("没有配置附魔书箱，无法自动补书");
            return false;
        }

        Set<RegistryKey<Enchantment>> needed = collectNeededEnchantments(selectedType);
        if (needed.isEmpty()) return false;

        neededBookKeys = needed;
        pendingBookNeeds.clear();
        pendingBookNeeds.addAll(needed);
        pendingBookNeeds.sort(Comparator.comparing(this::getEnchantKeyword));
        pendingBookNeedIndex = 0;
        pausedForBookEmpty = false;
        chestTask = ChestTask.TakeBook;
        chestTaskPos = null;
        setNext(AutoEnchantmentStep.TakeBook, 0);
        dbg("开始从附魔书箱补书，需要附魔数=" + needed.size());
        dbg("本轮附魔书关键词: " + needed.stream()
            .sorted(Comparator.comparing(this::getEnchantKeyword))
            .map(this::getEnchantKeyword)
            .collect(Collectors.joining(" / ")));
        return true;
    }

    private boolean tryStartOutputUnload() {
        if (outputChests.isEmpty()) return false;

        AutoEnchantmentType selectedType = type.get();
        boolean hasUnloadable = false;
        boolean reservedSwordKept = false;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isEmpty() || !matchesTypeItem(selectedType, stack.getItem())) continue;
            if (!getMissing(stack, selectedType).isEmpty()) continue;

            if (!reservedSwordKept && shouldReserveFinishedSword(selectedType, stack)) {
                reservedSwordKept = true;
                continue;
            }

            hasUnloadable = true;
            break;
        }
        if (!hasUnloadable) return false;

        chestTask = ChestTask.PutOutput;
        chestTaskPos = findNearest(outputChests);
        setNext(AutoEnchantmentStep.Put, 0);
        dbg("开始向成品箱卸货，目标=" + chestTaskPos);
        return chestTaskPos != null;
    }

    private Set<RegistryKey<Enchantment>> collectNeededEnchantments(AutoEnchantmentType selectedType) {
        HashSet<RegistryKey<Enchantment>> needed = new HashSet<>();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isEmpty() || !matchesTypeItem(selectedType, stack.getItem())) continue;
            needed.addAll(getMissing(stack, selectedType));
        }
        return needed;
    }

    private void handleTakeEquipChest() {
        if (!ensureChestOpen(chestTaskPos, AutoEnchantmentStep.TakeEquip)) return;
        if (!(mc.player.currentScreenHandler instanceof GenericContainerScreenHandler handler)) {
            return;
        }

        AutoEnchantmentType selectedType = type.get();
        int rows = handler.getRows();
        int chestSlots = rows * 9;

        boolean moved = false;
        for (int i = 0; i < chestSlots; i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (stack.isEmpty() || !matchesTypeItem(selectedType, stack.getItem())) continue;

            quickMoveScreenSlot(handler, i);
            dbg("已从材料箱拿取装备，槽位=" + i);
            moved = true;
            break;
        }

        closeChestTask(moved ? "材料补给完成" : "材料箱未找到对应装备", moved ? AutoEnchantmentStep.Next : AutoEnchantmentStep.None);
    }

    private void handleTakeBookChest() {
        if (pendingBookNeedIndex >= pendingBookNeeds.size()) {
            closeChestTask("附魔书补给完成", AutoEnchantmentStep.Next);
            return;
        }

        RegistryKey<Enchantment> needKey = pendingBookNeeds.get(pendingBookNeedIndex);
        List<BlockPos> targets = keywordBookChests.getOrDefault(needKey, List.of());
        if (targets.isEmpty()) {
            if (!pausedForBookEmpty) {
                dbg(getEnchantKeyword(needKey) + "附魔书已用完，暂停等待补货");
                pausedForBookEmpty = true;
            }
            scanChestRoles();
            setNext(AutoEnchantmentStep.TakeBook, 40);
            return;
        }

        pausedForBookEmpty = false;
        if (chestTaskPos == null || !targets.contains(chestTaskPos)) {
            chestTaskPos = findNearest(targets);
        }

        if (!ensureChestOpen(chestTaskPos, AutoEnchantmentStep.TakeBook)) return;
        if (!(mc.player.currentScreenHandler instanceof GenericContainerScreenHandler handler)) {
            return;
        }

        int rows = handler.getRows();
        int chestSlots = rows * 9;
        int foundSlot = -1;
        int requiredLevel = type.get().getRequiredLevel(needKey);

        for (int i = 0; i < chestSlots; i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (!stack.isOf(Items.ENCHANTED_BOOK)) continue;

            Set<RegistryKey<Enchantment>> enchants = EnchantmentUtils.getEnchantment(stack);
            if (!enchants.contains(needKey)) continue;
            if (EnchantmentUtils.getLevel(stack, needKey) < requiredLevel) continue;

            foundSlot = i;
            break;
        }

        if (foundSlot != -1) {
            quickMoveScreenSlot(handler, foundSlot);
            dbg("已拿取附魔书: " + getEnchantKeyword(needKey) + " (箱子槽位=" + foundSlot + ")");
            pendingBookNeedIndex++;
            chestTaskPos = null;
            if (mc.player.currentScreenHandler instanceof GenericContainerScreenHandler) {
                mc.player.closeHandledScreen();
            }
            setNext(AutoEnchantmentStep.TakeBook, 2);
        } else {
            dbg("当前箱子缺少关键词: " + getEnchantKeyword(needKey) + "，切换下一个同关键词箱子");
            List<BlockPos> list = keywordBookChests.get(needKey);
            if (list != null) {
                list.remove(chestTaskPos);
            }
            chestTaskPos = null;
            if (mc.player.currentScreenHandler instanceof GenericContainerScreenHandler) {
                mc.player.closeHandledScreen();
            }
            setNext(AutoEnchantmentStep.TakeBook, 2);
        }
    }

    private void handlePutOutputChest() {
        if (!ensureChestOpen(chestTaskPos, AutoEnchantmentStep.Put)) return;
        if (!(mc.player.currentScreenHandler instanceof GenericContainerScreenHandler handler)) {
            return;
        }

        AutoEnchantmentType selectedType = type.get();
        int rows = handler.getRows();
        int chestSlots = rows * 9;
        int playerStart = chestSlots;
        int moved = 0;
        boolean keptReservedSword = false;

        for (int i = playerStart; i < handler.slots.size(); i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (stack.isEmpty() || !matchesTypeItem(selectedType, stack.getItem())) continue;
            if (!getMissing(stack, selectedType).isEmpty()) continue;

            if (!keptReservedSword && shouldReserveFinishedSword(selectedType, stack)) {
                keptReservedSword = true;
                dbg("保留一把满附魔合金剑，不进行卸货");
                continue;
            }

            quickMoveScreenSlot(handler, i);
            moved++;
            dbg("已卸货成品装备，玩家槽位=" + i);
        }

        closeChestTask(moved > 0 ? "成品卸货完成" : "没有可卸货成品", AutoEnchantmentStep.Next);
    }

    private boolean shouldReserveFinishedSword(AutoEnchantmentType selectedType, ItemStack stack) {
        if (selectedType != AutoEnchantmentType.Sword && selectedType != AutoEnchantmentType.PvPSword) {
            return false;
        }

        if (!stack.isOf(Items.DIAMOND_SWORD) && !stack.isOf(Items.NETHERITE_SWORD)) {
            return false;
        }

        return getMissing(stack, selectedType).isEmpty();
    }

    private boolean ensureChestOpen(BlockPos targetPos, AutoEnchantmentStep stepWhenWaiting) {
        if (targetPos == null) {
            finish("chest task missing target position");
            return false;
        }

        if (mc.player.currentScreenHandler instanceof GenericContainerScreenHandler) {
            return true;
        }

        if (!(mc.world.getBlockState(targetPos).getBlock() instanceof ChestBlock)) {
            finish("target chest missing at " + targetPos);
            return false;
        }

        interactBlock(Hand.MAIN_HAND, targetPos.toCenterPos(), Direction.UP, targetPos);
        dbg("尝试打开箱子=" + targetPos);
        setNext(stepWhenWaiting, 4);
        return false;
    }

    private void closeChestTask(String debugMessage, AutoEnchantmentStep next) {
        dbg(debugMessage);
        if (mc.player.currentScreenHandler instanceof GenericContainerScreenHandler) {
            mc.player.closeHandledScreen();
        }

        chestTask = ChestTask.None;
        chestTaskPos = null;
        neededBookKeys = Set.of();
        pendingBookNeeds.clear();
        pendingBookNeedIndex = 0;
        pausedForBookEmpty = false;
        setNext(next, 2);
    }

    private BlockPos findNearest(List<BlockPos> positions) {
        if (positions.isEmpty()) return null;

        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : positions) {
            double dist = pos.toCenterPos().squaredDistanceTo(mc.player.getPos());
            if (dist < bestDist) {
                bestDist = dist;
                best = pos;
            }
        }
        return best;
    }

    private Set<RegistryKey<Enchantment>> getMissing(ItemStack stack, AutoEnchantmentType selectedType) {
        Set<RegistryKey<Enchantment>> missing = new HashSet<>();
        for (RegistryKey<Enchantment> key : selectedType.getAll()) {
            int currentLevel = EnchantmentUtils.getLevel(stack, key);
            int needLevel = selectedType.getRequiredLevel(key);
            if (currentLevel < needLevel) {
                missing.add(key);
            }
        }
        return missing;
    }

    private BookPick findBestBookForMissing(Set<RegistryKey<Enchantment>> missing, AutoEnchantmentType selectedType) {
        return findBestBookForMissing(new StageRule(missing, false, Set.of()), selectedType);
    }

    private BookPick findBestBookForMissing(StageRule rule, AutoEnchantmentType selectedType) {
        int bestSlot = -1;
        int bestScore = 0;

        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!stack.isOf(Items.ENCHANTED_BOOK)) continue;

            Set<RegistryKey<Enchantment>> bookEnchants = EnchantmentUtils.getEnchantment(stack);
            if (bookEnchants.isEmpty()) continue;

            boolean avoided = false;
            for (RegistryKey<Enchantment> avoid : rule.avoidKeys) {
                if (bookEnchants.contains(avoid)) {
                    avoided = true;
                    break;
                }
            }
            if (avoided) continue;

            int matches = 0;
            int score = 0;
            for (RegistryKey<Enchantment> key : bookEnchants) {
                if (rule.requiredKeys.contains(key)) {
                    int level = EnchantmentUtils.getLevel(stack, key);
                    if (level < selectedType.getRequiredLevel(key)) {
                        continue;
                    }

                    matches++;
                    score += selectedType.getPriorityWeight(key);
                    score += Math.max(level, 1) * 2;
                }
            }

            if (matches == 0) continue;
            if (rule.requireAllInOneBook && matches < rule.requiredKeys.size()) continue;

            // Keep preferring books that hit multiple targets, then use weighted order to break ties.
            score += matches * 100;

            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }

        if (bestSlot != -1) {
            return new BookPick(bestSlot, -1, false, bestScore);
        }

        // If this stage expects a combined book but none exists, try combining two single books first.
        if (rule.requireAllInOneBook && rule.requiredKeys.size() == 2) {
            RegistryKey<Enchantment> first = null;
            RegistryKey<Enchantment> second = null;
            for (RegistryKey<Enchantment> key : rule.requiredKeys) {
                if (first == null) first = key;
                else if (second == null) second = key;
            }

            if (first != null && second != null) {
                int firstSlot = findSingleBookForKey(first, rule.avoidKeys, selectedType.getRequiredLevel(first), -1);
                int secondSlot = findSingleBookForKey(second, rule.avoidKeys, selectedType.getRequiredLevel(second), firstSlot);

                if (firstSlot != -1 && secondSlot != -1) {
                    int score = 100 + selectedType.getPriorityWeight(first) + selectedType.getPriorityWeight(second);
                    return new BookPick(firstSlot, secondSlot, true, score);
                }
            }
        }

        return new BookPick(-1, -1, false, 0);
    }

    private int findSingleBookForKey(RegistryKey<Enchantment> key, Set<RegistryKey<Enchantment>> avoidKeys, int requiredLevel, int excludeSlot) {
        int bestSlot = -1;
        int bestLevel = 0;

        for (int i = 0; i < 36; i++) {
            if (i == excludeSlot) continue;

            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!stack.isOf(Items.ENCHANTED_BOOK)) continue;

            Set<RegistryKey<Enchantment>> enchants = EnchantmentUtils.getEnchantment(stack);
            if (!enchants.contains(key)) continue;

            boolean avoided = false;
            for (RegistryKey<Enchantment> avoid : avoidKeys) {
                if (enchants.contains(avoid)) {
                    avoided = true;
                    break;
                }
            }
            if (avoided) continue;

            int level = EnchantmentUtils.getLevel(stack, key);
            if (level < requiredLevel) continue;

            if (level > bestLevel) {
                bestLevel = level;
                bestSlot = i;
            }
        }

        return bestSlot;
    }

    private WorkCandidate findBestWorkCandidate(AutoEnchantmentType selectedType) {
        WorkCandidate best = null;

        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isEmpty()) continue;
            if (!matchesTypeItem(selectedType, stack.getItem())) continue;

            Set<RegistryKey<Enchantment>> missing = getMissing(stack, selectedType);
            if (missing.isEmpty()) continue;

            StageRule rule = getStageRule(selectedType, missing);
            BookPick pick = findBestBookForMissing(rule, selectedType);
            if (pick.slot == -1) continue;

            int cTargetSlot = i;
            Item cTargetItem = stack.getItem();
            int cBookSlot = pick.slot;
            int cSecondBookSlot = -1;
            boolean cCombiningBooks = false;

            if (pick.combineBooks) {
                cTargetSlot = pick.slot;
                cTargetItem = Items.ENCHANTED_BOOK;
                cBookSlot = -1;
                cSecondBookSlot = pick.secondSlot;
                cCombiningBooks = true;
            }

            WorkCandidate candidate = new WorkCandidate(cTargetSlot, cTargetItem, rule.requiredKeys, cBookSlot, cSecondBookSlot, cCombiningBooks, pick.score);
            if (best == null || candidate.score > best.score) {
                best = candidate;
            }
        }

        return best;
    }

    private boolean hasAnyIncompleteTarget(AutoEnchantmentType selectedType) {
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isEmpty()) continue;
            if (!matchesTypeItem(selectedType, stack.getItem())) continue;
            if (!getMissing(stack, selectedType).isEmpty()) return true;
        }
        return false;
    }

    private StageRule getStageRule(AutoEnchantmentType selectedType, Set<RegistryKey<Enchantment>> missing) {
        // Strict formula-based staged flow to reduce anvil penalty.
        switch (selectedType) {
            case Helmet -> {
                // {[(头盔 + 水下呼吸III) + (保护IV + 经验修补)] + (耐久III + 水下速掘)}
                if (missing.contains(Enchantments.RESPIRATION)) {
                    return new StageRule(
                        Set.of(Enchantments.RESPIRATION),
                        false,
                        Set.of(Enchantments.PROTECTION, Enchantments.MENDING, Enchantments.UNBREAKING, Enchantments.AQUA_AFFINITY)
                    );
                }

                Set<RegistryKey<Enchantment>> pm = pairMissing(missing, Enchantments.PROTECTION, Enchantments.MENDING);
                if (!pm.isEmpty()) {
                    return new StageRule(pm, pm.size() > 1, Set.of(Enchantments.UNBREAKING, Enchantments.AQUA_AFFINITY));
                }

                Set<RegistryKey<Enchantment>> ua = pairMissing(missing, Enchantments.UNBREAKING, Enchantments.AQUA_AFFINITY);
                if (!ua.isEmpty()) {
                    return new StageRule(ua, ua.size() > 1, Set.of());
                }
            }

            case Chestplate -> {
                // [(胸甲 + 保护IV) + (耐久III + 经验修补)]
                if (missing.contains(Enchantments.PROTECTION)) {
                    return new StageRule(
                        Set.of(Enchantments.PROTECTION),
                        false,
                        Set.of(Enchantments.UNBREAKING, Enchantments.MENDING)
                    );
                }

                Set<RegistryKey<Enchantment>> um = pairMissing(missing, Enchantments.UNBREAKING, Enchantments.MENDING);
                if (!um.isEmpty()) {
                    return new StageRule(um, um.size() > 1, Set.of());
                }
            }

            case Leggings -> {
                // [(护腿 + 保护IV) + (耐久III + 经验修补)]
                if (missing.contains(Enchantments.PROTECTION)) {
                    return new StageRule(
                        Set.of(Enchantments.PROTECTION),
                        false,
                        Set.of(Enchantments.UNBREAKING, Enchantments.MENDING)
                    );
                }

                Set<RegistryKey<Enchantment>> um = pairMissing(missing, Enchantments.UNBREAKING, Enchantments.MENDING);
                if (!um.isEmpty()) {
                    return new StageRule(um, um.size() > 1, Set.of());
                }
            }

            case PvPLeggings -> {
                // PVP腿甲: 将保护替换为爆炸保护
                if (missing.contains(Enchantments.BLAST_PROTECTION)) {
                    return new StageRule(
                        Set.of(Enchantments.BLAST_PROTECTION),
                        false,
                        Set.of(Enchantments.UNBREAKING, Enchantments.MENDING)
                    );
                }

                Set<RegistryKey<Enchantment>> um = pairMissing(missing, Enchantments.UNBREAKING, Enchantments.MENDING);
                if (!um.isEmpty()) {
                    return new StageRule(um, um.size() > 1, Set.of());
                }
            }

            case Boots -> {
                // {[(靴子 + 深海探索者III) + (保护IV + 耐久III)] + (摔落缓冲IV + 经验修补)}
                if (missing.contains(Enchantments.DEPTH_STRIDER)) {
                    return new StageRule(
                        Set.of(Enchantments.DEPTH_STRIDER),
                        false,
                        Set.of(Enchantments.PROTECTION, Enchantments.UNBREAKING, Enchantments.FEATHER_FALLING, Enchantments.MENDING)
                    );
                }

                Set<RegistryKey<Enchantment>> pu = pairMissing(missing, Enchantments.PROTECTION, Enchantments.UNBREAKING);
                if (!pu.isEmpty()) {
                    return new StageRule(pu, pu.size() > 1, Set.of(Enchantments.FEATHER_FALLING, Enchantments.MENDING));
                }

                Set<RegistryKey<Enchantment>> fm = pairMissing(missing, Enchantments.FEATHER_FALLING, Enchantments.MENDING);
                if (!fm.isEmpty()) {
                    return new StageRule(fm, fm.size() > 1, Set.of());
                }
            }

            case Sword, PvPSword -> {
                // { [ [(剑 + 抢夺III) + (横扫III + 耐久III)] + (锋利V + 击退II)] + (火焰附加II + 经验修补)}
                if (missing.contains(Enchantments.LOOTING)) {
                    return new StageRule(
                        Set.of(Enchantments.LOOTING),
                        false,
                        Set.of(Enchantments.SWEEPING_EDGE, Enchantments.UNBREAKING, Enchantments.SHARPNESS, Enchantments.KNOCKBACK, Enchantments.FIRE_ASPECT, Enchantments.MENDING)
                    );
                }

                Set<RegistryKey<Enchantment>> su = pairMissing(missing, Enchantments.SWEEPING_EDGE, Enchantments.UNBREAKING);
                if (!su.isEmpty()) {
                    return new StageRule(su, su.size() > 1, Set.of(Enchantments.SHARPNESS, Enchantments.KNOCKBACK, Enchantments.FIRE_ASPECT, Enchantments.MENDING));
                }

                Set<RegistryKey<Enchantment>> sk = pairMissing(missing, Enchantments.SHARPNESS, Enchantments.KNOCKBACK);
                if (!sk.isEmpty()) {
                    return new StageRule(sk, sk.size() > 1, Set.of(Enchantments.FIRE_ASPECT, Enchantments.MENDING));
                }

                Set<RegistryKey<Enchantment>> fm = pairMissing(missing, Enchantments.FIRE_ASPECT, Enchantments.MENDING);
                if (!fm.isEmpty()) {
                    return new StageRule(fm, fm.size() > 1, Set.of());
                }
            }

            case SilkPickaxe -> {
                // {[(镐 + 效率V) + (耐久III + 经验修补)] + 精准采集}
                if (missing.contains(Enchantments.EFFICIENCY)) {
                    return new StageRule(
                        Set.of(Enchantments.EFFICIENCY),
                        false,
                        Set.of(Enchantments.UNBREAKING, Enchantments.MENDING, Enchantments.SILK_TOUCH)
                    );
                }

                Set<RegistryKey<Enchantment>> um = pairMissing(missing, Enchantments.UNBREAKING, Enchantments.MENDING);
                if (!um.isEmpty()) {
                    return new StageRule(um, um.size() > 1, Set.of(Enchantments.SILK_TOUCH));
                }

                if (missing.contains(Enchantments.SILK_TOUCH)) {
                    return new StageRule(Set.of(Enchantments.SILK_TOUCH), false, Set.of());
                }
            }

            case FortunePickaxe -> {
                // {[(镐 + 时运III) + (耐久III + 经验修补)] + 效率V}
                if (missing.contains(Enchantments.FORTUNE)) {
                    return new StageRule(
                        Set.of(Enchantments.FORTUNE),
                        false,
                        Set.of(Enchantments.UNBREAKING, Enchantments.MENDING, Enchantments.EFFICIENCY)
                    );
                }

                Set<RegistryKey<Enchantment>> um = pairMissing(missing, Enchantments.UNBREAKING, Enchantments.MENDING);
                if (!um.isEmpty()) {
                    return new StageRule(um, um.size() > 1, Set.of(Enchantments.EFFICIENCY));
                }

                if (missing.contains(Enchantments.EFFICIENCY)) {
                    return new StageRule(Set.of(Enchantments.EFFICIENCY), false, Set.of());
                }
            }

            case SilkShovel -> {
                // [(锹 + 效率V) + (耐久III + 经验修补)]
                if (missing.contains(Enchantments.EFFICIENCY)) {
                    return new StageRule(
                        Set.of(Enchantments.EFFICIENCY),
                        false,
                        Set.of(Enchantments.UNBREAKING, Enchantments.MENDING)
                    );
                }

                Set<RegistryKey<Enchantment>> um = pairMissing(missing, Enchantments.UNBREAKING, Enchantments.MENDING);
                if (!um.isEmpty()) {
                    return new StageRule(um, um.size() > 1, Set.of());
                }
            }

            case Trident -> {
                // {[(三叉戟 + 穿刺V) + (激流III + 经验修补)] + 耐久III}
                if (missing.contains(Enchantments.IMPALING)) {
                    return new StageRule(
                        Set.of(Enchantments.IMPALING),
                        false,
                        Set.of(Enchantments.RIPTIDE, Enchantments.UNBREAKING, Enchantments.MENDING)
                    );
                }

                Set<RegistryKey<Enchantment>> rm = pairMissing(missing, Enchantments.RIPTIDE, Enchantments.MENDING);
                if (!rm.isEmpty()) {
                    return new StageRule(rm, rm.size() > 1, Set.of(Enchantments.UNBREAKING));
                }

                if (missing.contains(Enchantments.UNBREAKING)) {
                    return new StageRule(Set.of(Enchantments.UNBREAKING), false, Set.of());
                }
            }

            case FlintAndSteel, Shield, CarrotOnAStick, WarpedFungusOnAStick, Brush, Elytra -> {
                // [(工具 + 耐久III) + 经验修补]
                if (missing.contains(Enchantments.UNBREAKING)) {
                    return new StageRule(Set.of(Enchantments.UNBREAKING), false, Set.of(Enchantments.MENDING));
                }
                if (missing.contains(Enchantments.MENDING)) {
                    return new StageRule(Set.of(Enchantments.MENDING), false, Set.of());
                }
            }

        }

        return new StageRule(missing, false, Set.of());
    }

    private Set<RegistryKey<Enchantment>> pairMissing(
        Set<RegistryKey<Enchantment>> missing,
        RegistryKey<Enchantment> first,
        RegistryKey<Enchantment> second
    ) {
        HashSet<RegistryKey<Enchantment>> out = new HashSet<>();
        if (missing.contains(first)) out.add(first);
        if (missing.contains(second)) out.add(second);
        return out;
    }

    private boolean matchesTypeItem(AutoEnchantmentType selectedType, Item item) {
        Item expected = selectedType.getItem();
        if (item == expected) return true;

        if (expected == Items.DIAMOND_PICKAXE) return item == Items.NETHERITE_PICKAXE;
        if (expected == Items.DIAMOND_SHOVEL) return item == Items.NETHERITE_SHOVEL;
        if (expected == Items.DIAMOND_SWORD) return item == Items.NETHERITE_SWORD;
        if (expected == Items.DIAMOND_HELMET) return item == Items.NETHERITE_HELMET;
        if (expected == Items.DIAMOND_CHESTPLATE) return item == Items.NETHERITE_CHESTPLATE;
        if (expected == Items.DIAMOND_LEGGINGS) return item == Items.NETHERITE_LEGGINGS;
        if (expected == Items.DIAMOND_BOOTS) return item == Items.NETHERITE_BOOTS;

        return false;
    }

    private boolean openNearbyAnvil() {
        if (anvilPos != null && !isAnvil(mc.world.getBlockState(anvilPos).getBlock())) {
            if (tryRestoreAnvilAtTrackedPos()) {
                return true;
            }
        }

        if (anvilPos == null || !isAnvil(mc.world.getBlockState(anvilPos).getBlock())) {
            anvilPos = findNearestAnvil();
        }
        if (anvilPos == null) {
            return false;
        }

        Direction side = Direction.UP;
        dbg("尝试打开铁砧，位置=" + anvilPos);
        interactBlock(Hand.MAIN_HAND, anvilPos.toCenterPos(), side, anvilPos);
        setNext(AutoEnchantmentStep.UseAnvil, 4);
        return true;
    }

    private BlockPos findNearestAnvil() {
        BlockPos center = mc.player.getBlockPos();
        int r = anvilRange.get();
        BlockPos bestLowest = null;
        BlockPos bestAny = null;
        double bestLowestDist = Double.MAX_VALUE;
        double bestDist = Double.MAX_VALUE;

        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    BlockPos pos = center.add(x, y, z);
                    if (!isAnvil(mc.world.getBlockState(pos).getBlock())) continue;

                    double dist = pos.toCenterPos().squaredDistanceTo(mc.player.getPos());
                    if (dist < bestDist) {
                        bestDist = dist;
                        bestAny = pos;
                    }

                    boolean isLowest = !isAnvil(mc.world.getBlockState(pos.down()).getBlock());
                    if (isLowest && dist < bestLowestDist) {
                        bestLowestDist = dist;
                        bestLowest = pos;
                    }
                }
            }
        }

        if (bestLowest != null) {
            dbg("选择铁砧柱底部位置=" + bestLowest);
            return bestLowest;
        }
        return bestAny;
    }

    private boolean isAnvil(Block block) {
        return block == Blocks.ANVIL || block == Blocks.CHIPPED_ANVIL || block == Blocks.DAMAGED_ANVIL;
    }

    private boolean tryRestoreAnvilAtTrackedPos() {
        if (anvilPos == null) return false;

        PlaceData placeData = SettingUtils.getPlaceData(anvilPos);
        if (!placeData.valid()) {
            dbg("铁砧损坏，但当前位置暂时无法补放: " + anvilPos);
            return false;
        }

        Hand hand = null;
        boolean swappedHotbar = false;
        boolean pickedFromInventory = false;

        if (isAnvilItem(mc.player.getMainHandStack())) {
            hand = Hand.MAIN_HAND;
        } else if (isAnvilItem(mc.player.getOffHandStack())) {
            hand = Hand.OFF_HAND;
        } else {
            FindItemResult hotbarAnvil = InvUtils.findInHotbar(this::isAnvilItem);
            if (hotbarAnvil.found()) {
                InvUtils.swap(hotbarAnvil.slot(), true);
                swappedHotbar = true;
            } else {
                int invSlot = findMainInventoryAnvilSlot();
                if (invSlot != -1 && BOInvUtils.pickSwitch(invSlot)) {
                    pickedFromInventory = true;
                }
            }

            if (isAnvilItem(mc.player.getMainHandStack())) {
                hand = Hand.MAIN_HAND;
            } else if (isAnvilItem(mc.player.getOffHandStack())) {
                hand = Hand.OFF_HAND;
            }
        }

        if (hand == null) {
            if (swappedHotbar) InvUtils.swapBack();
            if (pickedFromInventory) BOInvUtils.pickSwapBack();
            dbg("铁砧损坏，背包和热栏都没有可补放的铁砧");
            return false;
        }

        placeBlock(hand, placeData.pos().toCenterPos(), placeData.dir(), placeData.pos());
        dbg("检测到铁砧损坏，已尝试自动补放铁砧: " + anvilPos);

        if (swappedHotbar) InvUtils.swapBack();
        if (pickedFromInventory) BOInvUtils.pickSwapBack();

        setNext(AutoEnchantmentStep.UseAnvil, 4);
        return true;
    }

    private int findMainInventoryAnvilSlot() {
        for (int i = 9; i < 36; i++) {
            if (isAnvilItem(mc.player.getInventory().getStack(i))) {
                return i;
            }
        }
        return -1;
    }

    private boolean isAnvilItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Item item = stack.getItem();
        return item == Items.ANVIL || item == Items.CHIPPED_ANVIL || item == Items.DAMAGED_ANVIL;
    }

    private boolean quickMoveInventorySlotToOpenScreen(ScreenHandler handler, int invSlot) {
        int handlerSlot = toHandlerSlot(invSlot, handler);
        if (handlerSlot < 0 || handlerSlot >= handler.slots.size()) return false;

        Slot slot = handler.getSlot(handlerSlot);
        if (slot == null || slot.getStack().isEmpty()) return false;

        quickMoveScreenSlot(handler, handlerSlot);
        return true;
    }

    private void quickMoveScreenSlot(ScreenHandler handler, int slotId) {
        mc.interactionManager.clickSlot(handler.syncId, slotId, 0, SlotActionType.QUICK_MOVE, mc.player);
    }

    private int toHandlerSlot(int inventorySlot, ScreenHandler handler) {
        if (inventorySlot < 0 || inventorySlot > 35 || handler == null) return -1;

        int playerBase = handler.slots.size() - 36;
        if (playerBase < 0) return -1;

        if (inventorySlot < 9) return playerBase + 27 + inventorySlot;
        return playerBase + (inventorySlot - 9);
    }

    private boolean hasCustomName(ItemStack stack, String expected) {
        Text custom = stack.get(DataComponentTypes.CUSTOM_NAME);
        return custom != null && expected.equals(custom.getString());
    }

    private void finish(String reason) {
        dbg("流程结束，原因=" + reason);
        sendDisableMsg(reason);
        toggle();
    }

    private void dbg(String msg) {
        if (!debugCn.get()) return;
        sendMessage(Text.of("[BlackOut] Auto Enchantment [调试] " + msg), debugLineId++);
    }

    private String getEnchantKeyword(RegistryKey<Enchantment> key) {
        if (key == Enchantments.RESPIRATION) return "水下呼吸";
        if (key == Enchantments.UNBREAKING) return "耐久";
        if (key == Enchantments.PROTECTION || key == Enchantments.BLAST_PROTECTION) return "保护";
        if (key == Enchantments.MENDING) return "经验修补";
        if (key == Enchantments.AQUA_AFFINITY) return "水下速掘";
        if (key == Enchantments.DEPTH_STRIDER) return "深海探索者";
        if (key == Enchantments.FEATHER_FALLING) return "摔落缓冲";
        if (key == Enchantments.LOOTING) return "抢夺";
        if (key == Enchantments.SWEEPING_EDGE) return "横扫";
        if (key == Enchantments.SHARPNESS) return "锋利";
        if (key == Enchantments.FIRE_ASPECT) return "火焰附加";
        if (key == Enchantments.KNOCKBACK) return "击退";
        if (key == Enchantments.EFFICIENCY) return "效率";
        if (key == Enchantments.SILK_TOUCH) return "精准";
        if (key == Enchantments.FORTUNE) return "时运";
        if (key == Enchantments.IMPALING) return "穿刺";
        if (key == Enchantments.RIPTIDE) return "激流";
        return key.getValue().getPath();
    }

    private static class BookPick {
        private final int slot;
        private final int secondSlot;
        private final boolean combineBooks;
        private final int score;

        private BookPick(int slot, int secondSlot, boolean combineBooks, int score) {
            this.slot = slot;
            this.secondSlot = secondSlot;
            this.combineBooks = combineBooks;
            this.score = score;
        }
    }

    private static class WorkCandidate {
        private final int targetSlot;
        private final Item targetItem;
        private final Set<RegistryKey<Enchantment>> missing;
        private final int bookSlot;
        private final int secondBookSlot;
        private final boolean combiningBooks;
        private final int score;

        private WorkCandidate(int targetSlot, Item targetItem, Set<RegistryKey<Enchantment>> missing, int bookSlot, int secondBookSlot, boolean combiningBooks, int score) {
            this.targetSlot = targetSlot;
            this.targetItem = targetItem;
            this.missing = missing;
            this.bookSlot = bookSlot;
            this.secondBookSlot = secondBookSlot;
            this.combiningBooks = combiningBooks;
            this.score = score;
        }
    }

    private static class StageRule {
        private final Set<RegistryKey<Enchantment>> requiredKeys;
        private final boolean requireAllInOneBook;
        private final Set<RegistryKey<Enchantment>> avoidKeys;

        private StageRule(Set<RegistryKey<Enchantment>> requiredKeys, boolean requireAllInOneBook, Set<RegistryKey<Enchantment>> avoidKeys) {
            this.requiredKeys = requiredKeys;
            this.requireAllInOneBook = requireAllInOneBook;
            this.avoidKeys = avoidKeys;
        }
    }

    private enum ChestRole {
        None,
        Material,
        Book,
        Output
    }

    private enum ChestTask {
        None,
        TakeEquip,
        TakeBook,
        PutOutput
    }
}

