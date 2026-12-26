package com.forgemagic.fabric;

import com.forgemagic.api.ClassId;
import com.forgemagic.api.SkillAction;
import com.forgemagic.api.SkillDefinition;
import net.minecraft.server.level.ServerPlayer;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Optional Bedrock UI bridge. It uses reflection so the Fabric mod remains valid without
 * Floodgate/Cumulus, while connected Bedrock players get native tappable forms.
 */
public final class BedrockFormService {
    private static final String ICON_ROOT = "textures/ui/forge_solo/icons/";
    private static final String CUMULUS_IMAGE_TYPE = "org.geysermc.cumulus.util.FormImage$Type";

    private BedrockFormService() { }

    public static boolean showSkillPanel(ServerPlayer player, List<SkillDefinition> skills, int upgradePoints,
                                         double cooldownReduction, double manaReduction, double strengthEnhancement,
                                         Consumer<String> onAction) {
        if (skills == null || skills.isEmpty()) return false;
        String className = classNameFrom(skills.getFirst().id());
        String content = "PLAYER / STATUS  •  " + className + "\n"
                + "UPGRADE POINTS  " + upgradePoints + "\n"
                + String.format(Locale.ROOT, "CDR %.3f  •  MANA %.3f  •  STR %.3f\n\n", cooldownReduction, manaReduction, strengthEnhancement)
                + "QUICK SKILLS\n"
                + skills.stream().limit(3).map(SkillDefinition::displayName).collect(Collectors.joining("  •  "))
                + "\n\nSelect a skill to cast. Server checks mana, cooldowns and class access.";
        List<String> labels = new java.util.ArrayList<>(java.util.stream.IntStream.range(0, skills.size())
                .mapToObj(index -> (index < 3 ? "QUICK " + (index + 1) + "  •  " : "") + skillButtonLabel(skills.get(index)))
                .toList());
        labels.add("UPGRADES  ›");
        labels.add("MENU  ›");
        labels.add("× CLOSE LOADOUT");
        List<String> images = new java.util.ArrayList<>(skills.stream().map(skill -> ICON_ROOT + iconFor(skill.action())).toList());
        images.add(""); images.add(""); images.add("");
        return showButtons(player, "FORGE SOLO  •  SKILL LOADOUT", content, labels, images, index -> {
            if (index >= 0 && index < skills.size()) onAction.accept("cast:" + skills.get(index).id());
            else if (index == skills.size()) onAction.accept("open:upgrades");
            else if (index == skills.size() + 1) onAction.accept("open:menu");
        });
    }

    public static boolean showUpgradePanel(ServerPlayer player, int points, double cooldownReduction,
                                           double manaReduction, double strengthEnhancement,
                                           Consumer<String> onAction) {
        String content = "UPGRADE POINTS  " + points + "\n"
                + String.format(Locale.ROOT, "COOLDOWN  %.3f\nMANA EFFICIENCY  %.3f\nSTRENGTH  %.3f\n\n",
                cooldownReduction, manaReduction, strengthEnhancement)
                + "Each upgrade spends one point. All purchases are validated by the server.";
        List<String> labels = List.of("＋ COOLDOWN  •  0.005", "＋ MANA EFFICIENCY  •  0.007",
                "＋ STRENGTH  •  0.03", "‹ SKILLS", "MENU  ›", "× CLOSE LOADOUT");
        List<String> images = List.of(ICON_ROOT + "arcane.png", ICON_ROOT + "nature.png",
                ICON_ROOT + "impact.png", "", "", "");
        return showButtons(player, "FORGE SOLO  •  UPGRADES", content, labels, images, index -> {
            switch (index) {
                case 0 -> onAction.accept("upgrade:cooldown");
                case 1 -> onAction.accept("upgrade:mana");
                case 2 -> onAction.accept("upgrade:strength");
                case 3 -> onAction.accept("open:skills");
                case 4 -> onAction.accept("open:menu");
                default -> { }
            }
        });
    }

    public static boolean showMenuPanel(ServerPlayer player, Consumer<String> onAction) {
        List<String> labels = new java.util.ArrayList<>(List.of(
                "WAYPOINTS", "QUEST BOARD", "ARCANA", "CLASS STATUS", "PLAYER MENU",
                "RETURN MENU", "LEADERBOARD", "MUSIC MENU", "CRAFTSMAN MENU",
                "ESCHER DUNGEON", "MINEMAS CHRISTMAS WORLD",
                "MINEMAS STATUS", "MINEMAS JOIN", "MINEMAS LEADERBOARD", "MINEMAS REWARDS",
                "MINEMAS PARTY CREATE", "MINEMAS PARTY ACCEPT", "MINEMAS PARTY DECLINE",
                "MINEMAS PARTY LEAVE", "MINEMAS PARTY INFO", "MINEMAS PARTY LEADERBOARD",
                "MINEMAS PARTY DISBAND"));
        List<String> commands = new java.util.ArrayList<>(List.of(
                "waypoints", "quests", "arcana", "class", "fern", "fern return",
                "leaderboard", "fern music", "craftsman", "waypoint dungeon", "fern minemas",
                "minemas status", "minemas join", "minemas leaderboard", "minemas rewards",
                "minemas party create", "minemas party accept", "minemas party decline",
                "minemas party leave", "minemas party info", "minemas party leaderboard",
                "minemas party disband"));
        if (ForgeSoloFabric.isAdmin(player)) {
            labels.add("§cADMIN SECTION  •  OPEN ADMIN PANEL");
            commands.add("fern admin");
        }
        labels.add("‹ SKILLS");
        labels.add("UPGRADES  ›");
        labels.add("× CLOSE LOADOUT");
        List<String> images = Collections.nCopies(labels.size(), "");
        String content = "PLAYER COMMANDS  •  MINEMAS  •  WAYPOINTS"
                + (ForgeSoloFabric.isAdmin(player) ? "\nADMIN SECTION — operator controls" : "")
                + "\nChoose an action. Server permissions remain enforced.";
        int skillsIndex = commands.size();
        return showButtons(player, "FORGE SOLO  •  MENU", content, labels, images, index -> {
            if (index >= 0 && index < commands.size()) onAction.accept("command:" + commands.get(index));
            else if (index == skillsIndex) onAction.accept("open:skills");
            else if (index == skillsIndex + 1) onAction.accept("open:upgrades");
        });
    }

    public static boolean showClassPanel(ServerPlayer player, List<ClassId> options, Consumer<ClassId> onClass) {
        List<String> labels = options.stream().map(BedrockFormService::classButtonLabel).toList();
        List<String> images = options.stream().map(clazz -> ICON_ROOT + iconFor(clazz)).toList();
        return showButtons(player, "CHOOSE YOUR CLASS",
                "Choose carefully: your class is permanent after selection.\nTap one of the five class buttons to continue.",
                labels, images, index -> {
                    if (index >= 0 && index < options.size()) onClass.accept(options.get(index));
                });
    }

    /** Kept as a plain-button entry point for future forms that do not have pack artwork. */
    public static boolean showButtons(ServerPlayer player, String title, String content,
                                       List<String> labels, Consumer<Integer> onSelect) {
        return showButtons(player, title, content, labels, Collections.nCopies(labels.size(), ""), onSelect);
    }

    private static boolean showButtons(ServerPlayer player, String title, String content,
                                       List<String> labels, List<String> images, Consumer<Integer> onSelect) {
        try {
            Class<?> apiClass = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            Object floodgatePlayer = apiClass.getMethod("getPlayer", java.util.UUID.class)
                    .invoke(api, player.getUUID());
            if (floodgatePlayer == null) {
                ForgeSoloFabric.LOGGER.warn("Bedrock form unavailable: FloodgateApi.getPlayer returned null for UUID {}",
                        player.getUUID());
                return false;
            }

            Class<?> simpleFormClass = Class.forName("org.geysermc.cumulus.form.SimpleForm");
            Object builder = simpleFormClass.getMethod("builder").invoke(null);
            invokeFluent(builder, "title", String.class, title);
            invokeFluent(builder, "content", String.class, content);

            Method buttonMethod = findSingleArgumentMethod(builder.getClass(), "button", String.class);
            Method validResultHandler = findConsumerMethod(builder.getClass(), "validResultHandler");
            if (buttonMethod == null || validResultHandler == null) {
                String available = java.util.Arrays.stream(builder.getClass().getMethods())
                        .filter(method -> method.getName().equals("button")
                                || method.getName().equals("validResultHandler"))
                        .map(Method::toGenericString)
                        .collect(Collectors.joining(" | "));
                ForgeSoloFabric.LOGGER.warn(
                        "Bedrock form unavailable: Cumulus SimpleForm builder is missing a plain button or form-level result handler on {}. Available methods: {}",
                        builder.getClass().getName(), available.isBlank() ? "<none>" : available);
                return false;
            }

            Method imageButtonMethod = null;
            Object pathType = null;
            try {
                Class<?> imageTypeClass = Class.forName(CUMULUS_IMAGE_TYPE);
                imageButtonMethod = findImageButtonMethod(builder.getClass(), imageTypeClass);
                pathType = enumValue(imageTypeClass, "PATH");
            } catch (ClassNotFoundException | LinkageError ignored) {
                // Older or partial Cumulus integrations still get usable text buttons.
            }

            Consumer<Object> responseHandler = response -> {
                try {
                    Object selectedValue = response.getClass().getMethod("clickedButtonId").invoke(response);
                    if (!(selectedValue instanceof Number selectedNumber)) {
                        ForgeSoloFabric.LOGGER.warn("Cumulus returned a non-numeric button id for UUID {}",
                                player.getUUID());
                        return;
                    }
                    int selected = selectedNumber.intValue();
                    if (selected < 0 || selected >= labels.size()) return;
                    var server = player.level().getServer();
                    if (server != null) server.execute(() -> onSelect.accept(selected));
                } catch (ReflectiveOperationException | RuntimeException callbackFailure) {
                    ForgeSoloFabric.LOGGER.warn("Could not handle Bedrock form response for UUID {}",
                            player.getUUID(), callbackFailure);
                }
            };
            validResultHandler.invoke(builder, responseHandler);

            for (int index = 0; index < labels.size(); index++) {
                String imagePath = index < images.size() ? images.get(index) : "";
                if (imageButtonMethod != null && pathType != null && imagePath != null && !imagePath.isBlank()) {
                    try {
                        imageButtonMethod.invoke(builder, labels.get(index), pathType, imagePath);
                    } catch (ReflectiveOperationException | RuntimeException imageFailure) {
                        buttonMethod.invoke(builder, labels.get(index));
                    }
                } else {
                    buttonMethod.invoke(builder, labels.get(index));
                }
            }

            Object form = builder.getClass().getMethod("build").invoke(builder);
            Method sendForm = findCompatibleSingleArgumentMethod(floodgatePlayer.getClass(), "sendForm", form);
            if (sendForm == null) {
                ForgeSoloFabric.LOGGER.warn("Bedrock form unavailable: no compatible sendForm method on {} for form {}",
                        floodgatePlayer.getClass().getName(), form.getClass().getName());
                return false;
            }
            Object result = sendForm.invoke(floodgatePlayer, form);
            if (result instanceof Boolean accepted && !accepted) {
                ForgeSoloFabric.LOGGER.warn("Floodgate rejected Bedrock form {} for UUID {}",
                        title, player.getUUID());
                return false;
            }
            ForgeSoloFabric.LOGGER.info("Sent Bedrock form '{}' to UUID {}",
                    title, player.getUUID());
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            ForgeSoloFabric.LOGGER.warn("Could not open Bedrock skill form for player {}", player.getUUID(), failure);
            return false;
        }
    }

    private static String skillButtonLabel(SkillDefinition skill) {
        return skill.displayName() + "\n" + String.format(Locale.ROOT, "%.0f mana · %.0fs cooldown",
                skill.baseMana(), skill.baseCooldownSeconds());
    }

    private static String classNameFrom(String skillId) {
        int separator = skillId == null ? -1 : skillId.indexOf('.');
        String value = separator < 0 ? "FERN" : skillId.substring(0, separator);
        return value.replace('_', ' ').toUpperCase(Locale.ROOT);
    }

    private static String classButtonLabel(ClassId clazz) {
        return switch (clazz) {
            case LUMBER -> "LUMBER · HEARTWOOD";
            case MINER -> "MINER · ETHERIUM";
            case CRAFTSMAN -> "CRAFTSMAN · MASTERWORK";
            case MARKSMAN -> "MARKSMAN · STORMCALLER";
            case HEALER -> "HEALER · WISE TOME";
            default -> clazz.name();
        };
    }

    private static String iconFor(ClassId clazz) {
        return switch (clazz) {
            case LUMBER -> "nature.png";
            case MINER -> "arcane.png";
            case CRAFTSMAN -> "impact.png";
            case MARKSMAN -> "shadow.png";
            case HEALER -> "radiant.png";
            default -> "arcane.png";
        };
    }

    private static String iconFor(SkillAction action) {
        return switch (action) {
            case HEAL, REGENERATION, PURIFY, ABSORPTION, ABSORB_DAMAGE, DAMAGE_REDUCTION -> "radiant.png";
            case ROOT, SLOW -> "shadow.png";
            case PROJECTILE_DAMAGE, ARROW_ACCURACY, ARROW_RECOVERY, KNOCKBACK -> "impact.png";
            case NIGHT_VISION, GLOW -> "arcane.png";
            case TREE_FELL, ORE_SENSE, ORE_PULL, AREA_MINE, HASTE, SPEED, FURNACE_SPEED,
                    CRAFT_REFUND, TOOL_REPAIR, MATERIAL_BONUS, PASSIVE_DURABILITY -> "nature.png";
            default -> "arcane.png";
        };
    }

    private static void invokeFluent(Object target, String name, Class<?> parameter, Object value)
            throws ReflectiveOperationException {
        Method method = target.getClass().getMethod(name, parameter);
        method.invoke(target, value);
    }

    private static Method findSingleArgumentMethod(Class<?> type, String name, Class<?> parameter) {
        for (Method method : type.getMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (method.getName().equals(name) && parameters.length == 1 && parameters[0] == parameter) {
                return method;
            }
        }
        return null;
    }

    private static Method findConsumerMethod(Class<?> type, String name) {
        for (Method method : type.getMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (method.getName().equals(name) && parameters.length == 1 && parameters[0] == Consumer.class) {
                return method;
            }
        }
        return null;
    }

    private static Method findImageButtonMethod(Class<?> type, Class<?> imageTypeClass) {
        for (Method method : type.getMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (method.getName().equals("button") && parameters.length == 3
                    && parameters[0] == String.class && parameters[1] == imageTypeClass
                    && parameters[2] == String.class) {
                return method;
            }
        }
        return null;
    }

    private static Object enumValue(Class<?> enumClass, String name) {
        if (!enumClass.isEnum()) return null;
        for (Object value : enumClass.getEnumConstants()) {
            if (value instanceof Enum<?> constant && constant.name().equals(name)) return value;
        }
        return null;
    }

    /**
     * Floodgate exposes multiple sendForm overloads across API versions. Select only an
     * overload whose declared parameter can actually accept the Cumulus form instance.
     */
    static Method findCompatibleSingleArgumentMethod(Class<?> type, String name, Object argument) {
        if (type == null || name == null || argument == null) return null;
        Class<?> argumentType = argument.getClass();
        for (Method method : type.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == 1
                    && method.getParameterTypes()[0].isAssignableFrom(argumentType)) {
                return method;
            }
        }
        return null;
    }
}
