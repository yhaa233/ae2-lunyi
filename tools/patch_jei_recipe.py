import io

p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\recipe\ConfigurableShapedRecipe.java'
s = io.open(p, encoding='utf-8').read()

# 1) 提供真实 ingredients，JEI 才能画出来
old = """    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {"""
new = """    /**
     * 真实材料列表（供 JEI 与配方书展示）。
     * <p>
     * 材料来自配置，因此这里必须在运行时解析成 {@link Ingredient}；
     * 空位与解析失败的槽位保持 {@link Ingredient#EMPTY}。
     */
    @Override
    public NonNullList<Ingredient> getIngredients() {
        NonNullList<Ingredient> list = NonNullList.withSize(9, Ingredient.EMPTY);
        List<? extends String> wanted = ingredientsFor(this.key);
        if (wanted.size() < 9) {
            return list;
        }
        for (int i = 0; i < 9; i++) {
            String want = wanted.get(i);
            if (want == null || want.isEmpty() || "air".equals(want) || "minecraft:air".equals(want)) {
                continue;
            }
            try {
                if (want.startsWith("#")) {
                    var tag = net.minecraft.tags.TagKey.create(
                            net.minecraft.core.registries.Registries.ITEM,
                            ResourceLocation.parse(want.substring(1)));
                    var holders = BuiltInRegistries.ITEM.getTag(tag);
                    if (holders.isPresent()) {
                        list.set(i, Ingredient.of(holders.get()));
                    }
                } else {
                    ResourceLocation id = ResourceLocation.tryParse(want);
                    Item item = id == null ? null : BuiltInRegistries.ITEM.get(id);
                    if (item != null && item != net.minecraft.world.item.Items.AIR) {
                        list.set(i, Ingredient.of(item));
                    }
                }
            } catch (Throwable ignored) {
                // 解析失败保持空位
            }
        }
        return list;
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {"""
if old in s:
    s = s.replace(old, new, 1)
    print('getIngredients added')

# 2) 不再 special，JEI 才显示
old2 = """    @Override
    public boolean isSpecial() {
        // 璁╅厤鏂逛功涓嶈灏濊瘯灞曠ず瀹冿紙鏉愭枡鏄繍琛屾椂鍐冲畾鐨勶級
        return true;
    }"""
new2 = """    @Override
    public boolean isSpecial() {
        // 材料已经在 getIngredients() 里解析出来，允许 JEI / 配方书展示
        return false;
    }"""
if old2 in s:
    s = s.replace(old2, new2, 1)
    print('isSpecial -> false')
else:
    # 注释可能是正常中文，用宽松匹配
    idx = s.find('public boolean isSpecial()')
    if idx > 0:
        end = s.index('}', idx)
        s = s[:idx] + 'public boolean isSpecial() {\n        return false;\n    ' + s[end:]
        print('isSpecial patched (loose)')

# 3) import Ingredient
if 'import net.minecraft.world.item.crafting.Ingredient;' not in s:
    s = s.replace('import net.minecraft.world.item.crafting.CraftingRecipe;',
                  'import net.minecraft.world.item.crafting.CraftingRecipe;\nimport net.minecraft.world.item.crafting.Ingredient;', 1)

io.open(p, 'w', encoding='utf-8').write(s)
print('done')
