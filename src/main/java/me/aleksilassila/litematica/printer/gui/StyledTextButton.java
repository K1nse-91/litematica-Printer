package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.render.GuiContext;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.EnumSet;
import java.util.Set;

/**
 * 支持内嵌十六进制颜色的按钮文本。
 *
 * <p>malilib 的按钮文本是纯 String 通道（ButtonBase.displayString），走原版字体渲染，
 * 只能解析 §0-§f 遗留格式码（16 色），原版不存在"§ + RGB"的写法，语言文件里写
 * {@code &#RRGGBB} 会被原样显示成乱码字符。本类把文本解析成带 Style 的组件
 * （RGB 十六进制 → {@code TextColor}，§ 码 → {@code ChatFormatting}），并在关闭
 * malilib 默认文本绘制后自行以组件路径绘制——组件样式携带真实 RGB 颜色。
 *
 * <p>语法：
 * <ul>
 *   <li>{@code &#RRGGBB} / {@code &rrggbb}：十六进制颜色（可任意取色，不受 16 色限制）</li>
 *   <li>{@code §0-§f}：原版遗留格式码（16 色），与原按钮行为一致</li>
 *   <li>{@code §r}：重置样式</li>
 * </ul>
 */
public class StyledTextButton extends ButtonGeneric {
    /**
     * 16 个颜色格式码显式集合：26.x 映射没有 ChatFormatting.isColor()，
     * 用常量集合判断"是否为颜色码"，四个版本通用（枚举常量名全版本稳定）
     */
    private static final Set<ChatFormatting> LEGACY_COLORS = EnumSet.of(
            ChatFormatting.BLACK, ChatFormatting.DARK_BLUE, ChatFormatting.DARK_GREEN,
            ChatFormatting.DARK_AQUA, ChatFormatting.DARK_RED, ChatFormatting.DARK_PURPLE,
            ChatFormatting.GOLD, ChatFormatting.GRAY, ChatFormatting.DARK_GRAY,
            ChatFormatting.BLUE, ChatFormatting.GREEN, ChatFormatting.AQUA,
            ChatFormatting.RED, ChatFormatting.LIGHT_PURPLE, ChatFormatting.YELLOW,
            ChatFormatting.WHITE);

    private final MutableComponent styledText;
    private final String strippedText;

    public StyledTextButton(int x, int y, int width, String text, String... hoverStrings) {
        // 宽度计算必须用去除颜色码后的文本：原版宽度计算只认 § 码（零宽），
        // 不认识 &#RRGGBB，不剥离会把 7 个无关字符算进按钮宽度
        super(x, y, width, 20, stripColorCodes(text), hoverStrings);
        this.strippedText = stripColorCodes(text);
        this.styledText = parseColorCodes(text);
        // displayString 置空 → 父类 drawText 因 isBlank 跳过默认绘制，改由 render 画组件
        this.setDisplayString("");
    }

    @Override
    public void render(GuiContext ctx, int mouseX, int mouseY, boolean selected) {
        if (!this.visible) return;
        super.render(ctx, mouseX, mouseY, selected);
        if (this.textRenderer.width(this.styledText) <= Math.max(0, this.width - 8)) {
            ctx.drawString(this.textRenderer, this.styledText,
                    this.x + (this.width - this.textRenderer.width(this.styledText)) / 2,
                    this.y + (this.height - 8) / 2, Glass.TEXT, true);
        } else {
            int available = Math.max(0, this.width - 8);
            String ellipsis = "…";
            int ellipsisWidth = this.textRenderer.width(ellipsis);
            var clipped = this.textRenderer.substrByWidth(this.styledText, Math.max(0, available - ellipsisWidth));
            int textWidth = this.textRenderer.width(clipped) + (available >= ellipsisWidth ? ellipsisWidth : 0);
            int textX = this.x + (this.width - textWidth) / 2;
            int textY = this.y + (this.height - 8) / 2;
            ctx.drawString(this.textRenderer, net.minecraft.locale.Language.getInstance().getVisualOrder(clipped),
                    textX, textY, Glass.TEXT, true);
            if (available >= ellipsisWidth) ctx.drawString(this.textRenderer, ellipsis,
                    textX + this.textRenderer.width(clipped), textY, Glass.TEXT, true);
        }
    }

    /**
     * 把 {@code &#RRGGBB} 与 {@code §x} 颜色码解析为带样式的组件。
     * 未知转义（孤立 § / & 等）按普通字符原样保留。
     */
    public static MutableComponent parseColorCodes(String text) {
        MutableComponent out = Component.empty();
        Style style = Style.EMPTY;
        StringBuilder buf = new StringBuilder();
        int i = 0;
        final int len = text.length();
        while (i < len) {
            char c = text.charAt(i);
            if (c == '§' && i + 1 < len) {
                ChatFormatting format = ChatFormatting.getByCode(text.charAt(i + 1));
                if (format == ChatFormatting.RESET) {
                    out = flush(out, buf, style);
                    style = Style.EMPTY;
                    i += 2;
                    continue;
                }
                if (format != null && LEGACY_COLORS.contains(format)) {
                    out = flush(out, buf, style);
                    style = style.withColor(TextColor.fromLegacyFormat(format));
                    i += 2;
                    continue;
                }
            } else if (c == '&' && i + 7 < len && text.charAt(i + 1) == '#' && isHexString(text, i + 2)) {
                out = flush(out, buf, style);
                // 上面 isHexString 已保证 "#RRGGBB" 格式合法，parse 不会失败
                TextColor color = TextColor.parseColor(text.substring(i + 1, i + 8)).getOrThrow();
                style = style.withColor(color);
                i += 8;
                continue;
            }
            buf.append(c);
            i++;
        }
        return flush(out, buf, style);
    }

    /** 去除 &#RRGGBB 与 §x 颜色码，得到用于宽度计算的纯文本 */
    public static String stripColorCodes(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        int i = 0;
        final int len = text.length();
        while (i < len) {
            char c = text.charAt(i);
            if (c == '§' && i + 1 < len && ChatFormatting.getByCode(text.charAt(i + 1)) != null) {
                i += 2;
                continue;
            }
            if (c == '&' && i + 7 < len && text.charAt(i + 1) == '#' && isHexString(text, i + 2)) {
                i += 8;
                continue;
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static MutableComponent flush(MutableComponent out, StringBuilder buf, Style style) {
        if (buf.length() > 0) {
            out = out.append(Component.literal(buf.toString()).withStyle(style));
            buf.setLength(0);
        }
        return out;
    }

    private static boolean isHexString(String text, int start) {
        if (start + 6 > text.length()) {
            return false;
        }
        for (int i = start; i < start + 6; i++) {
            char c = text.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) {
                return false;
            }
        }
        return true;
    }
}
