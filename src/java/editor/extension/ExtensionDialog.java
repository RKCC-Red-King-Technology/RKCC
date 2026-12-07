package extension;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridLayout;
import java.awt.event.KeyEvent;
import java.util.concurrent.ExecutionException;

import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;

import editor.FlatScrollBarUI;
import editor.Theme;

/** Job: the screen where the user sees, adds, removes and refreshes VS Code extensions. */
public class ExtensionDialog extends JDialog {

    private final ExtensionManager manager;

    private final DefaultListModel<ExtensionInfo> listModel = new DefaultListModel<>();
    private final JList<ExtensionInfo> list = new JList<>(listModel);

    private final JLabel countLabel = new JLabel();
    private final JLabel messageLabel = new JLabel(" ");

    private final JTextField idField = new JTextField(22);
    private final JTextField versionField = new JTextField(8);

    private final JButton refreshButton = makeButton("Refresh from VS Code");
    private final JButton removeButton = makeButton("Remove selected");
    private final JButton addButton = makeButton("Add");

    private boolean busy = false;

    public ExtensionDialog(Frame owner, ExtensionManager manager) {
        super(owner, "VS Code Extensions", true);
        this.manager = manager;

        getContentPane().setBackground(Theme.EDITOR_BG);
        add(buildHeader(), BorderLayout.NORTH);
        add(buildList(), BorderLayout.CENTER);
        add(buildFooter(), BorderLayout.SOUTH);

        setupEvents();

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(560, 400));
        setSize(640, 520);
        setLocationRelativeTo(owner);

        boolean loaded = manager.loadSaved();
        showList();
        updateRemoveButton();

        if (loaded) {
            showMessage(manager.getMessage(), false);
        }
        else {
            showMessage(manager.getMessage() + "  -  click 'Refresh from VS Code' to capture.", false);
        }
    }

    private JPanel buildHeader() {
        JLabel title = new JLabel("Installed VS Code extensions");
        title.setFont(new Font("Segoe UI", Font.BOLD, 15));
        title.setForeground(Theme.FG);

        countLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        countLabel.setForeground(Theme.FG_MUTED);

        JPanel left = new JPanel(new GridLayout(2, 1, 0, 2));
        left.setOpaque(false);
        left.add(title);
        left.add(countLabel);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        right.add(removeButton);
        right.add(refreshButton);

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Theme.TITLE_BG);
        header.setBorder(new CompoundBorder(
                new MatteBorder(0, 0, 1, 0, Theme.BORDER_COLOR),
                new EmptyBorder(10, 14, 10, 14)));
        header.add(left, BorderLayout.WEST);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    private JScrollPane buildList() {
        list.setBackground(Theme.EDITOR_BG);
        list.setForeground(Theme.FG);
        list.setSelectionBackground(Theme.SELECTION_BG);
        list.setSelectionForeground(Color.WHITE);
        list.setFont(new Font("Consolas", Font.PLAIN, 14));
        list.setFixedCellHeight(30);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value,
                                                          int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(l, value, index, isSelected, false);
                setBorder(new EmptyBorder(0, 14, 0, 14));
                return this;
            }
        });

        JScrollPane scroll = new JScrollPane(list,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(Theme.EDITOR_BG);
        scroll.getVerticalScrollBar().setUI(new FlatScrollBarUI());
        scroll.getVerticalScrollBar().setPreferredSize(new Dimension(12, 0));
        return scroll;
    }

    private JPanel buildFooter() {
        styleField(idField);
        styleField(versionField);

        JPanel inputRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        inputRow.setOpaque(false);
        inputRow.add(makeLabel("Extension id"));
        inputRow.add(idField);
        inputRow.add(makeLabel("Version"));
        inputRow.add(versionField);
        inputRow.add(addButton);

        messageLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        messageLabel.setBorder(new EmptyBorder(0, 8, 0, 0));

        JPanel footer = new JPanel(new GridLayout(2, 1, 0, 8));
        footer.setBackground(Theme.TITLE_BG);
        footer.setBorder(new CompoundBorder(
                new MatteBorder(1, 0, 0, 0, Theme.BORDER_COLOR),
                new EmptyBorder(12, 6, 12, 6)));
        footer.add(inputRow);
        footer.add(messageLabel);
        return footer;
    }

    private static JButton makeButton(String text) {
        JButton button = new JButton(text);
        button.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        button.setBackground(Theme.HOVER_BG);
        button.setForeground(Theme.FG);
        button.setFocusPainted(false);
        button.setBorder(new CompoundBorder(
                new LineBorder(Theme.BORDER_COLOR),
                new EmptyBorder(6, 14, 6, 14)));
        return button;
    }

    private static JLabel makeLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        label.setForeground(Theme.FG_MUTED);
        return label;
    }

    private static void styleField(JTextField field) {
        field.setFont(new Font("Consolas", Font.PLAIN, 14));
        field.setBackground(Theme.POPUP_BG);
        field.setForeground(Theme.FG);
        field.setCaretColor(Theme.CARET);
        field.setSelectionColor(Theme.SELECTION_BG);
        field.setDisabledTextColor(Theme.FG_MUTED);
        field.setBorder(new CompoundBorder(
                new LineBorder(Theme.BORDER_COLOR),
                new EmptyBorder(5, 8, 5, 8)));
    }

    private void setupEvents() {

        addButton.addActionListener(e -> addExtension());
        idField.addActionListener(e -> addExtension());
        versionField.addActionListener(e -> addExtension());

        removeButton.addActionListener(e -> removeSelected());
        refreshButton.addActionListener(e -> refresh());

        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateRemoveButton();
            }
        });

        getRootPane().registerKeyboardAction(
                e -> {
                    if (!busy) {
                        dispose();
                    }
                },
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    private void addExtension() {
        boolean added = manager.add(idField.getText(), versionField.getText());
        showMessage(manager.getMessage(), !added);

        if (added) {
            showList();

            int last = listModel.size() - 1;
            list.setSelectedIndex(last);
            list.ensureIndexIsVisible(last);

            idField.setText("");
            versionField.setText("");
            idField.requestFocusInWindow();
        }
    }

    private void removeSelected() {
        ExtensionInfo selected = list.getSelectedValue();

        if (selected == null) {
            showMessage("Select an extension in the list first.", true);
            return;
        }

        int answer = JOptionPane.showConfirmDialog(this,
                "Remove " + selected.getId() + "?",
                "Remove extension",
                JOptionPane.YES_NO_OPTION);

        if (answer != JOptionPane.YES_OPTION) {
            return;
        }

        int index = list.getSelectedIndex();
        boolean removed = manager.remove(selected.getId());
        showMessage(manager.getMessage(), !removed);

        if (removed) {
            showList();

            if (listModel.size() > 0) {
                list.setSelectedIndex(Math.min(index, listModel.size() - 1));
            }
        }
    }

    private void refresh() {
        if (manager.getCount() > 0) {
            int answer = JOptionPane.showConfirmDialog(this,
                    "The list will be replaced by what VS Code has installed.\n"
                            + "Extensions you added by hand will be lost. Continue?",
                    "Refresh from VS Code",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);

            if (answer != JOptionPane.YES_OPTION) {
                return;
            }
        }

        setBusy(true);
        showMessage("Capturing extensions from VS Code...", false);

        SwingWorker<Boolean, Void> worker = new SwingWorker<Boolean, Void>() {

            @Override
            protected Boolean doInBackground() {
                return manager.refreshFromVsCode();
            }

            @Override
            protected void done() {
                try {
                    boolean worked = get();
                    showList();
                    showMessage(manager.getMessage(), !worked);
                }
                catch (InterruptedException | ExecutionException e) {
                    showMessage("Refresh failed unexpectedly.", true);
                }
                setBusy(false);
            }
        };
        worker.execute();
    }

    private void showList() {
        listModel.clear();

        for (ExtensionInfo info : manager.getExtensions()) {
            listModel.addElement(info);
        }

        int count = manager.getCount();
        String word = (count == 1) ? " extension" : " extensions";
        countLabel.setText(count + word + "   -   saved in " + manager.getJsonPath());
    }

    private void showMessage(String text, boolean isError) {
        messageLabel.setText(text);
        messageLabel.setForeground(isError ? Theme.CLOSE_HOVER : Theme.FG_MUTED);
    }

    private void updateRemoveButton() {
        removeButton.setEnabled(list.getSelectedIndex() != -1);
    }

    private void setBusy(boolean busy) {
        this.busy = busy;
        setDefaultCloseOperation(busy ? DO_NOTHING_ON_CLOSE : DISPOSE_ON_CLOSE);
        refreshButton.setEnabled(!busy);
        addButton.setEnabled(!busy);
        idField.setEnabled(!busy);
        versionField.setEnabled(!busy);
        list.setEnabled(!busy);

        if (busy) {
            removeButton.setEnabled(false);
        }
        else {
            updateRemoveButton();
        }
    }
}
