package iscot.client.gui;

import java.awt.*;
import javax.swing.*;

// base dos icones dos atuadores: guarda se está ativo e redesenha qd muda
public abstract class ComponentState extends JPanel {

    private boolean ativo;

    protected ComponentState() {
        setPreferredSize(new Dimension(100, 100));
        setOpaque(false);
    }

    public final boolean isAtivo() {
        return ativo;
    }

    public final void setAtivo(boolean ativo) {
        // muda o estado sempre na thread do Swing, seja qual for a thread que chamou
        SwingUtilities.invokeLater(() -> {
            this.ativo = ativo;
            repaint();
        });
    }

    protected final Color corEstado() {
        return ativo
            ? new Color(30, 160, 75)
            : new Color(165, 170, 175);
    }

    @Override
    protected abstract void paintComponent(Graphics g);
}