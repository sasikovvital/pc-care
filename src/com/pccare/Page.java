package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/** Страница с вертикальной прокруткой, растягиваемая по ширине окна. */
@SuppressWarnings({"serial", "this-escape"})
public class Page extends JPanel implements Scrollable {
    public Page() {
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setOpaque(false);
        setBorder(new EmptyBorder(24, 30, 30, 30));
    }

    public void gap(int h) { add(Box.createVerticalStrut(h)); }

    /** Добавляет компонент, выровненный по левому краю. */
    public <T extends Component> T addL(T c) {
        if (c instanceof JComponent jc) jc.setAlignmentX(Component.LEFT_ALIGNMENT);
        super.add(c);
        return c;
    }

    @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
    @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 18; }
    @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 140; }
    @Override public boolean getScrollableTracksViewportWidth() { return true; }
    @Override public boolean getScrollableTracksViewportHeight() { return false; }
}
