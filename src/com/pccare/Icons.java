package com.pccare;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/** Векторные иконки (рисуются кодом, без внешних файлов). Координатная сетка 24x24. */
public final class Icons {
    private Icons() {
    }

    public static void paint(Graphics2D g0, String name, double x, double y, double size, Color color) {
        if (name == null || color == null) return;
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_STROKE_CONTROL, java.awt.RenderingHints.VALUE_STROKE_PURE);
        g.translate(x, y);
        g.scale(size / 24.0, size / 24.0);
        g.setColor(color);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (name) {
            case "home" -> {
                poly(g, false, 3.2, 11.2, 12, 3.6, 20.8, 11.2);
                Path2D p = new Path2D.Double();
                p.moveTo(5.6, 9.6);
                p.lineTo(5.6, 19.4);
                p.curveTo(5.6, 20.2, 6.2, 20.8, 7.0, 20.8);
                p.lineTo(17.0, 20.8);
                p.curveTo(17.8, 20.8, 18.4, 20.2, 18.4, 19.4);
                p.lineTo(18.4, 9.6);
                g.draw(p);
                g.draw(new RoundRectangle2D.Double(9.8, 14.2, 4.4, 6.6, 1.6, 1.6));
            }
            case "rocket" -> {
                Path2D body = new Path2D.Double();
                body.moveTo(12.0, 2.8);
                body.curveTo(15.8, 5.4, 17.0, 9.8, 15.6, 14.4);
                body.lineTo(8.4, 14.4);
                body.curveTo(7.0, 9.8, 8.2, 5.4, 12.0, 2.8);
                body.closePath();
                g.draw(body);
                g.draw(new Ellipse2D.Double(10.2, 7.4, 3.6, 3.6));
                poly(g, false, 8.4, 14.6, 6.2, 17.4, 6.6, 19.8, 9.4, 18.4);
                poly(g, false, 15.6, 14.6, 17.8, 17.4, 17.4, 19.8, 14.6, 18.4);
                poly(g, false, 10.4, 17.6, 12, 21.4, 13.6, 17.6);
            }
            case "activity" -> poly(g, false, 3.2, 12.6, 7.2, 12.6, 9.8, 6.8, 13.6, 17.8, 16.2, 12.6, 20.8, 12.6);
            case "box" -> {
                poly(g, true, 12, 3.2, 20.4, 7.6, 20.4, 16.4, 12, 20.8, 3.6, 16.4, 3.6, 7.6);
                poly(g, false, 3.6, 7.6, 12, 12.2, 20.4, 7.6);
                line(g, 12, 12.2, 12, 20.8);
                line(g, 15.8, 5.4, 7.6, 9.6);
            }
            case "grid" -> {
                g.draw(new RoundRectangle2D.Double(3.8, 3.8, 7.0, 7.0, 2.4, 2.4));
                g.draw(new RoundRectangle2D.Double(13.2, 3.8, 7.0, 7.0, 2.4, 2.4));
                g.draw(new RoundRectangle2D.Double(3.8, 13.2, 7.0, 7.0, 2.4, 2.4));
                g.draw(new RoundRectangle2D.Double(13.2, 13.2, 7.0, 7.0, 2.4, 2.4));
            }
            case "terminal" -> {
                g.draw(new RoundRectangle2D.Double(3.0, 4.4, 18.0, 15.2, 4.2, 4.2));
                poly(g, false, 7.2, 9.4, 10.2, 12.0, 7.2, 14.6);
                line(g, 12.8, 15.0, 17.0, 15.0);
            }
            case "monitor" -> {
                g.draw(new RoundRectangle2D.Double(3.0, 4.4, 18.0, 12.2, 3.4, 3.4));
                line(g, 12, 16.8, 12, 20.2);
                line(g, 8.2, 20.4, 15.8, 20.4);
            }
            case "wrench" -> {
                g.setStroke(new BasicStroke(2.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                line(g, 4.8, 19.2, 11.8, 12.2);
                g.draw(new Arc2D.Double(10.0, 2.6, 10.2, 10.2, 35, 285, Arc2D.OPEN));
                line(g, 19.2, 4.8, 17.2, 6.4);
                line(g, 19.0, 11.2, 16.8, 9.8);
            }
            case "save" -> {
                g.draw(new RoundRectangle2D.Double(3.6, 3.6, 16.8, 16.8, 4.2, 4.2));
                g.draw(new RoundRectangle2D.Double(7.4, 3.8, 8.6, 6.2, 2.0, 2.0));
                g.draw(new RoundRectangle2D.Double(7.2, 13.0, 9.6, 7.2, 2.2, 2.2));
            }
            case "cpu" -> {
                g.draw(new RoundRectangle2D.Double(6.4, 6.4, 11.2, 11.2, 3.0, 3.0));
                g.draw(new RoundRectangle2D.Double(9.8, 9.8, 4.4, 4.4, 1.4, 1.4));
                line(g, 9.4, 3.0, 9.4, 6.2);
                line(g, 14.6, 3.0, 14.6, 6.2);
                line(g, 9.4, 17.8, 9.4, 21.0);
                line(g, 14.6, 17.8, 14.6, 21.0);
                line(g, 3.0, 9.4, 6.2, 9.4);
                line(g, 3.0, 14.6, 6.2, 14.6);
                line(g, 17.8, 9.4, 21.0, 9.4);
                line(g, 17.8, 14.6, 21.0, 14.6);
            }
            case "hardDrive" -> {
                g.draw(new RoundRectangle2D.Double(3.2, 4.8, 17.6, 14.4, 3.6, 3.6));
                line(g, 3.6, 13.0, 20.4, 13.0);
                g.fill(new Ellipse2D.Double(6.6, 15.0, 2.2, 2.2));
                line(g, 11.4, 16.1, 17.0, 16.1);
            }
            case "cookie" -> {
                g.draw(new Ellipse2D.Double(3.2, 3.2, 17.6, 17.6));
                g.fill(new Ellipse2D.Double(7.2, 7.2, 2.8, 2.8));
                g.fill(new Ellipse2D.Double(13.2, 9.0, 2.6, 2.6));
                g.fill(new Ellipse2D.Double(8.4, 13.4, 2.6, 2.6));
                g.fill(new Ellipse2D.Double(14.2, 14.4, 2.2, 2.2));
            }
            case "clock" -> {
                g.draw(new Ellipse2D.Double(3.2, 3.2, 17.6, 17.6));
                poly(g, false, 12, 7.2, 12, 12.2, 15.4, 14.2);
            }
            case "history" -> {
                g.draw(new Arc2D.Double(3.4, 3.4, 17.2, 17.2, 35, 300, Arc2D.OPEN));
                poly(g, false, 4.0, 4.2, 17.6, 4.6, 17.2, 8.6);
                poly(g, false, 12, 7.6, 12, 12.2, 15.2, 14.0);
            }
            case "media", "play" -> {
                g.draw(new Ellipse2D.Double(3.0, 3.0, 18.0, 18.0));
                Path2D p = new Path2D.Double();
                p.moveTo(10.0, 8.2);
                p.lineTo(16.4, 12.0);
                p.lineTo(10.0, 15.8);
                p.closePath();
                g.fill(p);
            }
            case "image" -> {
                g.draw(new RoundRectangle2D.Double(3.0, 4.2, 18.0, 15.6, 4, 4));
                g.fill(new Ellipse2D.Double(7.0, 8.0, 3.0, 3.0));
                poly(g, false, 4.8, 17.2, 9.6, 12.6, 12.8, 15.4, 15.8, 12.2, 19.6, 16.2);
            }
            case "archive" -> {
                poly(g, true, 3.2, 8.4, 4.8, 4.2, 19.2, 4.2, 20.8, 8.4);
                poly(g, true, 4.6, 8.4, 4.6, 19.6, 19.4, 19.6, 19.4, 8.4);
                line(g, 4.8, 8.4, 19.2, 8.4);
                line(g, 10, 12.4, 14, 12.4);
            }
            case "folder" -> {
                Path2D p = folderPath();
                g.draw(p);
            }
            case "folderPlus" -> {
                g.draw(folderPath());
                line(g, 12, 10.6, 12, 16.4);
                line(g, 9.1, 13.5, 14.9, 13.5);
            }
            case "refresh" -> {
                poly(g, false, 20.2, 4.4, 20.2, 9.4, 15.2, 9.4);
                poly(g, false, 3.8, 19.6, 3.8, 14.6, 8.8, 14.6);
                Path2D p = new Path2D.Double();
                p.moveTo(3.9, 9.8);
                p.curveTo(5.2, 5.6, 11.4, 3.6, 15.6, 6.6);
                p.lineTo(20.2, 9.4);
                p.moveTo(20.1, 14.2);
                p.curveTo(18.8, 18.4, 12.6, 20.4, 8.4, 17.4);
                p.lineTo(3.8, 14.6);
                g.draw(p);
            }
            case "search" -> {
                g.draw(new Ellipse2D.Double(4.0, 4.0, 12.6, 12.6));
                line(g, 15.2, 15.2, 20.2, 20.2);
            }
            case "copy" -> {
                g.draw(new RoundRectangle2D.Double(8.6, 8.6, 11.6, 11.6, 3.4, 3.4));
                Path2D p = new Path2D.Double();
                p.moveTo(5.4, 15.4);
                p.lineTo(4.6, 14.6);
                p.lineTo(4.6, 5.6);
                p.curveTo(4.6, 4.7, 5.3, 4.0, 6.2, 4.0);
                p.lineTo(15.2, 4.0);
                p.lineTo(16.2, 4.8);
                g.draw(p);
            }
            case "external" -> {
                poly(g, false, 14.2, 4.2, 19.8, 4.2, 19.8, 9.8);
                line(g, 19.8, 4.2, 11.2, 12.8);
                Path2D p = new Path2D.Double();
                p.moveTo(18.8, 14.2);
                p.lineTo(18.8, 18.4);
                p.curveTo(18.8, 19.3, 18.0, 20.0, 17.2, 20.0);
                p.lineTo(5.6, 20.0);
                p.curveTo(4.7, 20.0, 4.0, 19.3, 4.0, 18.4);
                p.lineTo(4.0, 6.8);
                p.curveTo(4.0, 5.9, 4.7, 5.2, 5.6, 5.2);
                p.lineTo(9.8, 5.2);
                g.draw(p);
            }
            case "download" -> {
                line(g, 12, 4.0, 12, 15.0);
                poly(g, false, 7.4, 10.6, 12, 15.2, 16.6, 10.6);
                Path2D p = new Path2D.Double();
                p.moveTo(4.2, 16.2);
                p.lineTo(4.2, 18.4);
                p.curveTo(4.2, 19.3, 4.9, 20.0, 5.8, 20.0);
                p.lineTo(18.2, 20.0);
                p.curveTo(19.1, 20.0, 19.8, 19.3, 19.8, 18.4);
                p.lineTo(19.8, 16.2);
                g.draw(p);
            }
            case "eye" -> {
                g.draw(eyePath());
                g.draw(new Ellipse2D.Double(9.2, 9.2, 5.6, 5.6));
            }
            case "eyeOff" -> {
                g.draw(eyePath());
                g.draw(new Ellipse2D.Double(9.2, 9.2, 5.6, 5.6));
                line(g, 4.2, 4.2, 19.8, 19.8);
            }
            case "trash" -> {
                line(g, 3.6, 6.4, 20.4, 6.4);
                poly(g, true, 8.6, 6.4, 8.6, 4.0, 15.4, 4.0, 15.4, 6.4);
                Path2D p = new Path2D.Double();
                p.moveTo(5.8, 6.4);
                p.lineTo(6.8, 19.0);
                p.curveTo(6.9, 19.9, 7.5, 20.4, 8.4, 20.4);
                p.lineTo(15.6, 20.4);
                p.curveTo(16.5, 20.4, 17.1, 19.9, 17.2, 19.0);
                p.lineTo(18.2, 6.4);
                g.draw(p);
                line(g, 10.0, 10.4, 10.2, 16.6);
                line(g, 14.0, 10.4, 13.8, 16.6);
            }
            case "plus" -> {
                line(g, 12, 5, 12, 19);
                line(g, 5, 12, 19, 12);
            }
            case "minus" -> line(g, 5, 12, 19, 12);
            case "close" -> {
                line(g, 6.2, 6.2, 17.8, 17.8);
                line(g, 17.8, 6.2, 6.2, 17.8);
            }
            case "check" -> poly(g, false, 4.6, 12.6, 9.6, 17.6, 19.6, 6.6);
            case "shield" -> {
                Path2D p = new Path2D.Double();
                p.moveTo(12, 3.0);
                p.lineTo(19.4, 5.9);
                p.lineTo(19.4, 11.4);
                p.curveTo(19.4, 16.2, 16.2, 19.6, 12, 21.2);
                p.curveTo(7.8, 19.6, 4.6, 16.2, 4.6, 11.4);
                p.lineTo(4.6, 5.9);
                p.closePath();
                g.draw(p);
                poly(g, false, 8.6, 12.0, 11.0, 14.4, 15.6, 9.4);
            }
            case "lock" -> {
                g.draw(new RoundRectangle2D.Double(5.0, 10.4, 14.0, 9.8, 3.6, 3.6));
                Path2D p = new Path2D.Double();
                p.moveTo(8.2, 10.4);
                p.lineTo(8.2, 7.8);
                p.curveTo(8.2, 5.6, 9.9, 3.8, 12.0, 3.8);
                p.curveTo(14.1, 3.8, 15.8, 5.6, 15.8, 7.8);
                p.lineTo(15.8, 10.4);
                g.draw(p);
                g.fill(new Ellipse2D.Double(10.8, 13.5, 2.4, 2.4));
                line(g, 12, 15.6, 12, 17.4);
            }
            case "info" -> {
                g.draw(new Ellipse2D.Double(3.2, 3.2, 17.6, 17.6));
                line(g, 12, 11.0, 12, 16.6);
                g.fill(new Ellipse2D.Double(10.9, 7.2, 2.2, 2.2));
            }
            case "help" -> {
                g.draw(new Ellipse2D.Double(3.2, 3.2, 17.6, 17.6));
                g.setStroke(new BasicStroke(1f));
                Font old = g.getFont();
                g.setFont(new Font(Theme.FAMILY, Font.BOLD, 13).deriveFont(13f));
                java.awt.FontMetrics fm = g.getFontMetrics();
                String q = "?";
                float qx = (float) (12 - fm.stringWidth(q) / 2.0);
                float qy = (float) (12 + fm.getAscent() / 2.0 - 1.2);
                g.drawString(q, qx, qy);
                g.setFont(old);
            }
            case "bulb" -> {
                Path2D p = new Path2D.Double();
                p.moveTo(8.4, 15.2);
                p.curveTo(8.4, 13.6, 6.4, 12.4, 6.4, 9.6);
                p.curveTo(6.4, 6.4, 8.9, 4.2, 12.0, 4.2);
                p.curveTo(15.1, 4.2, 17.6, 6.4, 17.6, 9.6);
                p.curveTo(17.6, 12.4, 15.6, 13.6, 15.6, 15.2);
                p.closePath();
                g.draw(p);
                line(g, 9.0, 18.2, 15.0, 18.2);
                line(g, 10.2, 21.0, 13.8, 21.0);
            }
            case "sparkles" -> {
                Path2D p = new Path2D.Double();
                p.moveTo(10.5, 3.2);
                p.lineTo(12.6, 8.4);
                p.lineTo(17.8, 10.5);
                p.lineTo(12.6, 12.6);
                p.lineTo(10.5, 17.8);
                p.lineTo(8.4, 12.6);
                p.lineTo(3.2, 10.5);
                p.lineTo(8.4, 8.4);
                p.closePath();
                g.draw(p);
                line(g, 18.4, 15.2, 18.4, 20.4);
                line(g, 15.8, 17.8, 21.0, 17.8);
            }
            case "globe" -> {
                g.draw(new Ellipse2D.Double(3.2, 3.2, 17.6, 17.6));
                g.draw(new Ellipse2D.Double(8.2, 3.2, 7.6, 17.6));
                line(g, 3.4, 12, 20.6, 12);
            }
            case "file" -> {
                Path2D p = new Path2D.Double();
                p.moveTo(6.0, 3.2);
                p.lineTo(13.6, 3.2);
                p.lineTo(18.4, 8.0);
                p.lineTo(18.4, 19.4);
                p.curveTo(18.4, 20.2, 17.8, 20.8, 17.0, 20.8);
                p.lineTo(6.0, 20.8);
                p.curveTo(5.2, 20.8, 4.6, 20.2, 4.6, 19.4);
                p.lineTo(4.6, 4.6);
                p.curveTo(4.6, 3.8, 5.2, 3.2, 6.0, 3.2);
                p.closePath();
                g.draw(p);
                poly(g, false, 13.6, 3.4, 13.6, 8.0, 18.4, 8.0);
            }
            case "link" -> {
                Path2D p1 = new Path2D.Double();
                p1.moveTo(10.2, 13.2);
                p1.curveTo(11.8, 14.9, 14.6, 15.0, 16.3, 13.3);
                p1.lineTo(18.9, 10.7);
                p1.curveTo(20.6, 9.0, 20.6, 6.3, 18.9, 4.7);
                p1.curveTo(17.2, 3.0, 14.6, 3.0, 12.9, 4.7);
                p1.lineTo(11.5, 6.1);
                g.draw(p1);
                Path2D p2 = new Path2D.Double();
                p2.moveTo(13.8, 10.8);
                p2.curveTo(12.2, 9.1, 9.4, 9.0, 7.7, 10.7);
                p2.lineTo(5.1, 13.3);
                p2.curveTo(3.4, 15.0, 3.4, 17.7, 5.1, 19.3);
                p2.curveTo(6.8, 21.0, 9.4, 21.0, 11.1, 19.3);
                p2.lineTo(12.5, 17.9);
                g.draw(p2);
            }
            case "edit" -> {
                poly(g, true, 4.0, 20.0, 5.0, 15.0, 16.2, 3.8, 20.2, 7.8, 9.0, 19.0);
                line(g, 14.4, 5.6, 18.4, 9.6);
                line(g, 5.0, 15.0, 9.0, 19.0);
            }
            case "chevronDown" -> poly(g, false, 6.2, 9.4, 12, 15.2, 17.8, 9.4);
            case "chevronRight" -> poly(g, false, 9.4, 6.2, 15.2, 12, 9.4, 17.8);
            case "chevronUp" -> poly(g, false, 6.2, 14.6, 12, 8.8, 17.8, 14.6);
            case "database" -> {
                g.draw(new Ellipse2D.Double(4.4, 3.6, 15.2, 5.8));
                Path2D p = new Path2D.Double();
                p.moveTo(4.4, 6.5);
                p.lineTo(4.4, 17.5);
                p.curveTo(4.4, 19.1, 7.8, 20.4, 12.0, 20.4);
                p.curveTo(16.2, 20.4, 19.6, 19.1, 19.6, 17.5);
                p.lineTo(19.6, 6.5);
                g.draw(p);
                Path2D q = new Path2D.Double();
                q.moveTo(4.4, 12.0);
                q.curveTo(4.4, 13.6, 7.8, 14.9, 12.0, 14.9);
                q.curveTo(16.2, 14.9, 19.6, 13.6, 19.6, 12.0);
                g.draw(q);
            }
            case "sliders" -> {
                line(g, 4, 7, 20, 7);
                line(g, 4, 17, 20, 17);
                g.draw(new Ellipse2D.Double(7.6, 4.6, 4.8, 4.8));
                g.draw(new Ellipse2D.Double(12.6, 14.6, 4.8, 4.8));
            }
            case "bolt" -> {
                Path2D p = new Path2D.Double();
                p.moveTo(13.2, 2.6);
                p.lineTo(4.8, 13.6);
                p.lineTo(11.0, 13.6);
                p.lineTo(10.2, 21.4);
                p.lineTo(19.2, 10.2);
                p.lineTo(12.6, 10.2);
                p.closePath();
                g.draw(p);
            }
            case "pause" -> {
                line(g, 9.0, 6.0, 9.0, 18.0);
                line(g, 15.0, 6.0, 15.0, 18.0);
            }
            case "music" -> {
                line(g, 9.6, 17.2, 9.6, 6.2);
                line(g, 9.6, 6.2, 17.6, 4.4);
                line(g, 17.6, 4.4, 17.6, 15.2);
                g.fill(new Ellipse2D.Double(6.0, 15.6, 4.4, 3.4));
                g.fill(new Ellipse2D.Double(14.0, 13.6, 4.4, 3.4));
            }
            case "volume", "volumeOff" -> {
                Path2D sp = new Path2D.Double();
                sp.moveTo(3.6, 9.2);
                sp.lineTo(7.4, 9.2);
                sp.lineTo(12.2, 5.2);
                sp.lineTo(12.2, 18.8);
                sp.lineTo(7.4, 14.8);
                sp.lineTo(3.6, 14.8);
                sp.closePath();
                g.draw(sp);
                if (name.equals("volume")) {
                    g.draw(new Arc2D.Double(8.8, 7.6, 9.8, 8.8, -48, 96, Arc2D.OPEN));
                    g.draw(new Arc2D.Double(6.8, 5.0, 15.4, 14.0, -48, 96, Arc2D.OPEN));
                } else {
                    line(g, 15.4, 9.4, 20.4, 14.6);
                    line(g, 20.4, 9.4, 15.4, 14.6);
                }
            }
            case "dot" -> g.fill(new Ellipse2D.Double(6, 6, 12, 12));
            case "square" -> g.draw(new RoundRectangle2D.Double(5, 5, 14, 14, 4, 4));
            case "openFolder" -> {
                Path2D p = new Path2D.Double();
                p.moveTo(3.0, 18.4);
                p.lineTo(3.0, 6.4);
                p.curveTo(3.0, 5.6, 3.6, 5.0, 4.4, 5.0);
                p.lineTo(9.0, 5.0);
                p.lineTo(11.2, 7.4);
                p.lineTo(18.6, 7.4);
                p.curveTo(19.4, 7.4, 20.0, 8.0, 20.0, 8.8);
                p.lineTo(20.0, 10.0);
                g.draw(p);
                Path2D q = new Path2D.Double();
                q.moveTo(3.0, 18.4);
                q.lineTo(5.6, 10.8);
                q.lineTo(21.2, 10.8);
                q.lineTo(18.8, 18.4);
                q.closePath();
                g.draw(q);
            }
            case "boltCircle" -> {
                g.draw(new Ellipse2D.Double(3.0, 3.0, 18.0, 18.0));
                poly(g, true, 12.8, 6.6, 8.2, 12.6, 11.6, 12.6, 11.0, 17.4, 15.8, 11.2, 12.4, 11.2);
            }
            default -> {
                g.draw(new Ellipse2D.Double(4, 4, 16, 16));
                g.fill(new Ellipse2D.Double(10.4, 10.4, 3.2, 3.2));
            }
        }
        g.dispose();
    }

    /** Иконка для использования в Swing (например, стрелки дерева). */
    public static javax.swing.Icon swingIcon(String name, Color color, int size) {
        return new javax.swing.Icon() {
            @Override
            public void paintIcon(java.awt.Component c, java.awt.Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                paint(g2, name, x, y, size, color);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    private static Path2D folderPath() {
        Path2D p = new Path2D.Double();
        p.moveTo(3.0, 18.4);
        p.lineTo(3.0, 6.4);
        p.curveTo(3.0, 5.6, 3.6, 5.0, 4.4, 5.0);
        p.lineTo(9.0, 5.0);
        p.lineTo(11.2, 7.4);
        p.lineTo(18.8, 7.4);
        p.curveTo(19.6, 7.4, 20.2, 8.0, 20.2, 8.8);
        p.lineTo(20.2, 18.4);
        p.curveTo(20.2, 19.2, 19.6, 19.8, 18.8, 19.8);
        p.lineTo(4.4, 19.8);
        p.curveTo(3.6, 19.8, 3.0, 19.2, 3.0, 18.4);
        p.closePath();
        return p;
    }

    private static Path2D eyePath() {
        Path2D p = new Path2D.Double();
        p.moveTo(2.4, 12.0);
        p.curveTo(5.2, 6.9, 8.8, 5.0, 12.0, 5.0);
        p.curveTo(15.2, 5.0, 18.8, 6.9, 21.6, 12.0);
        p.curveTo(18.8, 17.1, 15.2, 19.0, 12.0, 19.0);
        p.curveTo(8.8, 19.0, 5.2, 17.1, 2.4, 12.0);
        p.closePath();
        return p;
    }

    private static void line(Graphics2D g, double x1, double y1, double x2, double y2) {
        g.draw(new java.awt.geom.Line2D.Double(x1, y1, x2, y2));
    }

    private static void poly(Graphics2D g, boolean close, double... xy) {
        Path2D p = new Path2D.Double();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i + 1 < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        if (close) p.closePath();
        g.draw(p);
    }
}
