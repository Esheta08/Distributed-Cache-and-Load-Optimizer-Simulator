package ui;

import javax.swing.*;
import java.awt.*;

public class DashBoard {

    private JLabel queueLabel;
    private JLabel requestLabel;
    private JLabel hitLabel;
    private JLabel missLabel;

    public DashBoard() {

        JFrame frame = new JFrame("System Dashboard");
        frame.setSize(400, 300);
        frame.setLayout(new GridLayout(4, 1));

        queueLabel = new JLabel("Queue Size: 0", SwingConstants.CENTER);
        requestLabel = new JLabel("Total Requests: 0", SwingConstants.CENTER);
        hitLabel = new JLabel("Cache Hits: 0", SwingConstants.CENTER);
        missLabel = new JLabel("Cache Misses: 0", SwingConstants.CENTER);

        Font font = new Font("Arial", Font.BOLD, 16);

        queueLabel.setFont(font);
        requestLabel.setFont(font);
        hitLabel.setFont(font);
        missLabel.setFont(font);

        frame.add(queueLabel);
        frame.add(requestLabel);
        frame.add(hitLabel);
        frame.add(missLabel);

        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setVisible(true);
    }

  
    public void update(int queueSize, int totalReq, int hits, int misses) {

        queueLabel.setText("Queue Size: " + queueSize);
        requestLabel.setText("Total Requests: " + totalReq);
        hitLabel.setText("Cache Hits: " + hits);
        missLabel.setText("Cache Misses: " + misses);
    }
}