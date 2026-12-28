package com.pccare;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;

/** Тонкий современный скроллбар без стрелок. */
@SuppressWarnings({"serial", "this-escape"})
public class FlatScrollBarUI extends BasicScrollBarUI {
    private final Color thumb = new Color(0x2B3350);
    private final Color thumbHover = new Color(0x4C5988);

    @Override
    protected void installDefaults() {
        super.installDefaults();
        // без этого JScrollBar закрашивает дорожку светлым системным фоном
        scrollbar.setOpaque(false);
        scrollbar.setBackground(new Color(0, 0, 0, 0));
    }

    @Override
    protected JButton createDecreaseButton(int orientation) {
        return zeroButton();
    }

    @Override
    protected JButton createIncreaseButton(int orientation) {
        return zeroButton();
    }

    private JButton zeroButton() {
        JButton b = new JButton();
        Dimension z = new Dimension(0, 0);
        b.setPreferredSize(z);
        b.setMinimumSize(z);
        b.setMaximumSize(z);
        b.setBorder(null);
        return b;
    }

    @Override
    protected void paintTrack(Graphics g, JComponent c, Rectangle trackBounds) {
        // прозрачная дорожка
    }

    @Override
    protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
        if (r.isEmpty() || !scrollbar.isEnabled()) return;
        Graphics2D g2 = Theme.prep(g);
        Color col = (isThumbRollover() || isDragging) ? thumbHover : thumb;
        if (scrollbar.getOrientation() == VERTICAL) {
            double w = Math.min(r.width - 4, 6);
            Theme.fillRound(g2, r.x + (r.width - w) / 2.0, r.y + 2, w, r.height - 4, w / 2.0, col);
        } else {
            double h = Math.min(r.height - 4, 6);
            Theme.fillRound(g2, r.x + 2, r.y + (r.height - h) / 2.0, r.width - 4, h, h / 2.0, col);
        }
        g2.dispose();
    }

    @Override
    public Dimension getPreferredSize(JComponent c) {
        if (scrollbar != null && scrollbar.getOrientation() == javax.swing.JScrollBar.HORIZONTAL) {
            return new Dimension(28, 10);
        }
        return new Dimension(10, 28);
    }
}
