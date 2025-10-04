import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EventObject;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.sql.*;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.io.FileNotFoundException;

/**
 * Attendance Management System built with Java Swing and SQLite.
 * Features: Student management, attendance marking (P/A), bulk student loading from file (CSV), 
 * full report generation, and absentees lookup.
 * * NOTE: This requires the SQLite JDBC driver JAR in the classpath to run.
 */
public class AttendanceApp {

    private JFrame frame;
    private JTable studentTable;
    private DefaultTableModel tableModel;
    private JTextField dateField; 

    // Helper record for holding bulk student data temporarily
    private record Student(String id, String name) {}
    
    // Database constant
    private final String DB_URL = "jdbc:sqlite:attendance.db";
    private final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    

    public static void main(String[] args) {
        // Ensure the SQLite JDBC driver is loaded
        try {
            // Attempt to load the SQLite driver class
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            JOptionPane.showMessageDialog(null, "SQLite JDBC driver not found. Please add the sqlite-jdbc JAR to your classpath.", "Driver Error", JOptionPane.ERROR_MESSAGE);
            e.printStackTrace();
            return;
        }
        SwingUtilities.invokeLater(() -> new AttendanceApp().createAndShowGui());
    }

    private void createAndShowGui() {
        frame = new JFrame("Attendance Management System (Database)");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(1000, 550); // Increased width for more buttons
        frame.setLayout(new BorderLayout());

        // Initialize the database tables if they don't exist
        initializeDatabase();

        // --- Top Panel for Date Selection and Actions ---
        JPanel topPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 10)); // Added horizontal gap for spacing
        
        JLabel dateLabel = new JLabel("Date:");
        dateField = new JTextField(LocalDate.now().format(DATE_FORMAT), 10);
        
        JButton submitButton = new JButton("Submit Attendance");
        submitButton.addActionListener(_ -> submitAttendance(dateField.getText()));

        JButton fullReportButton = new JButton("View Full Report");
        fullReportButton.addActionListener(_ -> showReport());

        JButton addStudentButton = new JButton("Add New Student");
        addStudentButton.addActionListener(_ -> addStudentDialog());
        
        // NEW FEATURE BUTTON: Load Students from File
        JButton bulkLoadButton = new JButton("Load Students from File");
        bulkLoadButton.addActionListener(_ -> loadStudentsFromFileDialog()); 
        
        JButton deleteStudentButton = new JButton("Delete Selected Student");
        deleteStudentButton.addActionListener(_ -> deleteSelectedStudent()); 

        topPanel.add(dateLabel);
        topPanel.add(dateField);
        topPanel.add(submitButton);
        topPanel.add(fullReportButton);
        topPanel.add(addStudentButton);
        topPanel.add(bulkLoadButton); // Added bulk load button
        topPanel.add(deleteStudentButton); 
        
        // --- Bottom Panel for Absentees Button ---
        JPanel bottomPanel = new JPanel(new FlowLayout());
        JButton absenteesButton = new JButton("View Absentees for Date");
        absenteesButton.addActionListener(_ -> showAbsentees(dateField.getText()));
        bottomPanel.add(absenteesButton);

        frame.add(topPanel, BorderLayout.NORTH);

        // --- Center Panel for Student List and Marking ---
        String[] columnNames = {"ID", "Name", "Attendance"};
        tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public Class<?> getColumnClass(int columnIndex) {
                // Ensure the Attendance column displays the custom component correctly
                return columnIndex == 2 ? String.class : super.getColumnClass(columnIndex);
            }

            @Override
            public boolean isCellEditable(int row, int column) {
                // Only the Attendance column is editable
                return column == 2;
            }
        };
        studentTable = new JTable(tableModel);
        
        // Set custom renderer and editor for the Attendance column (index 2)
        studentTable.getColumnModel().getColumn(2).setCellRenderer(new RadioButtonRenderer());
        studentTable.getColumnModel().getColumn(2).setCellEditor(new RadioButtonEditor(new JCheckBox()));
        studentTable.setRowHeight(30);

        frame.add(new JScrollPane(studentTable), BorderLayout.CENTER);
        frame.add(bottomPanel, BorderLayout.SOUTH);

        // Load students from DB on startup
        loadStudents();

        frame.setVisible(true);
    }
    
    // =========================================================================
    // ⬇️ DATABASE & DATA MANAGEMENT METHODS ⬇️
    // =========================================================================

    /**
     * Establishes a connection to the SQLite database.
     */
    private Connection getConnection() throws SQLException {
        return DriverManager.getConnection(DB_URL);
    }

    /**
     * Creates the necessary database tables (students and attendance_log) if they don't exist.
     */
    private void initializeDatabase() {
        try (Connection conn = getConnection(); Statement stmt = conn.createStatement()) {
            // Students Table
            String createStudents = "CREATE TABLE IF NOT EXISTS students ("
                                    + "student_id TEXT PRIMARY KEY NOT NULL,"
                                    + "student_name TEXT NOT NULL);";
            stmt.execute(createStudents);

            // Attendance Log Table (Uses ON DELETE CASCADE for automatic cleanup)
            String createLog = "CREATE TABLE IF NOT EXISTS attendance_log ("
                                + "attendance_date TEXT NOT NULL,"
                                + "student_id TEXT NOT NULL,"
                                + "status TEXT NOT NULL," // 'P' or 'A'
                                + "PRIMARY KEY (attendance_date, student_id),"
                                + "FOREIGN KEY (student_id) REFERENCES students(student_id) ON DELETE CASCADE);";
            stmt.execute(createLog);

            // Initial student data (for testing/first run)
            if (!hasStudents(conn)) {
                insertStudent(conn, "S001", "Alice Johnson");
                insertStudent(conn, "S002", "Bob Smith");
                insertStudent(conn, "S003", "Charlie Brown");
            }
            
        } catch (SQLException e) {
            JOptionPane.showMessageDialog(frame, "Database Initialization Error: " + e.getMessage(), "DB Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Checks if the students table has any records. */
    private boolean hasStudents(Connection conn) throws SQLException {
        String sql = "SELECT COUNT(*) FROM students";
        try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            return rs.getInt(1) > 0;
        }
    }

    /** Inserts a single student record into the database. */
    private void insertStudent(Connection conn, String id, String name) throws SQLException {
        String sql = "INSERT OR IGNORE INTO students(student_id, student_name) VALUES(?, ?)";
        try (PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, id);
            pstmt.setString(2, name);
            pstmt.executeUpdate();
        }
    }

    /** Loads all student records from the database and updates the JTable model. */
    private void loadStudents() {
        tableModel.setRowCount(0);
        String sql = "SELECT student_id, student_name FROM students ORDER BY student_id";
        
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            while (rs.next()) {
                String id = rs.getString("student_id");
                String name = rs.getString("student_name");
                // Default status is "P" for display before actual marking
                tableModel.addRow(new Object[]{id, name, "P"}); 
            }
        } catch (SQLException e) {
            JOptionPane.showMessageDialog(frame, "Error loading student data from DB: " + e.getMessage(), "DB Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Core function to insert a list of students using JDBC batching for efficiency.
     * Uses INSERT OR IGNORE to prevent adding duplicate IDs.
     */
    private void insertStudentsBulk(List<Student> students) {
        // INSERT OR IGNORE will skip insertion if the student_id already exists
        String sql = "INSERT OR IGNORE INTO students(student_id, student_name) VALUES(?, ?)";
        int totalCount = students.size();
        int successCount = 0;

        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            
            conn.setAutoCommit(false); // Start a transaction for batch processing

            for (Student student : students) {
                pstmt.setString(1, student.id());
                pstmt.setString(2, student.name());
                pstmt.addBatch(); // Add the current insert statement to the batch
            }

            int[] results = pstmt.executeBatch(); // Execute all batched statements
            conn.commit(); // Commit the entire transaction

            // Count successful unique insertions
            for (int result : results) {
                // Statement.SUCCESS_NO_INFO (-2) is common return for successful batched updates
                if (result == Statement.SUCCESS_NO_INFO || result >= 0) {
                    successCount++;
                }
            }

            JOptionPane.showMessageDialog(
                frame, 
                String.format("Bulk load complete!\nTotal lines processed: %d\nNew students added (or ignored if duplicate ID): %d", totalCount, successCount), 
                "Bulk Load Success", 
                JOptionPane.INFORMATION_MESSAGE
            );

        } catch (SQLException e) {
            JOptionPane.showMessageDialog(frame, "Database Error during bulk insert: " + e.getMessage(), "DB Error", JOptionPane.ERROR_MESSAGE);
            // Attempt rollback on failure
            try (Connection conn = getConnection()) {
                 if (conn != null) conn.rollback(); 
            } catch (SQLException rollbackEx) {
                 // Ignore rollback error
            }
        }
    }

    /**
     * Displays a file dialog and parses a selected CSV file (format: ID,Name) for bulk insertion.
     */
    private void loadStudentsFromFileDialog() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setCurrentDirectory(new java.io.File("."));
        fileChooser.setDialogTitle("Select a Student Data CSV File (ID,Name)");

        int result = fileChooser.showOpenDialog(frame);

        if (result == JFileChooser.APPROVE_OPTION) {
            java.io.File selectedFile = fileChooser.getSelectedFile();
            List<Student> studentsToInsert = new ArrayList<>();
            int linesRead = 0;
            
            try (BufferedReader br = new BufferedReader(new FileReader(selectedFile))) {
                String line;
                while ((line = br.readLine()) != null) {
                    linesRead++;
                    String[] parts = line.split(",", 2); // Split only on the first comma
                    if (parts.length == 2 && !parts[0].trim().isEmpty() && !parts[1].trim().isEmpty()) {
                        // Clean up and add to list
                        studentsToInsert.add(new Student(parts[0].trim(), parts[1].trim()));
                    } else if (!line.trim().isEmpty()) {
                        System.err.println("Skipping invalid line (must be 'ID,Name'): " + line);
                    }
                }
                
                if (!studentsToInsert.isEmpty()) {
                    insertStudentsBulk(studentsToInsert);
                    loadStudents(); // Refresh the table after insertion
                } else {
                    JOptionPane.showMessageDialog(frame, "No valid student records found in the file after processing " + linesRead + " lines.", "Warning", JOptionPane.WARNING_MESSAGE);
                }

            } catch (FileNotFoundException e) {
                JOptionPane.showMessageDialog(frame, "File not found: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            } catch (IOException e) {
                JOptionPane.showMessageDialog(frame, "Error reading file: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }


    /** Submits the attendance log for the current table state to the database. */
    private void submitAttendance(String dateStr) {
        if (!isValidDate(dateStr)) {
            JOptionPane.showMessageDialog(frame, "Invalid date format. Use YYYY-MM-DD.", "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }
        
        // Use INSERT OR REPLACE to handle re-submission/updates for the same date/student
        String sql = "INSERT OR REPLACE INTO attendance_log(attendance_date, student_id, status) VALUES(?, ?, ?)";

        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            
            conn.setAutoCommit(false); // Start transaction

            for (int i = 0; i < tableModel.getRowCount(); i++) {
                String studentId = (String) tableModel.getValueAt(i, 0);
                String status = (String) tableModel.getValueAt(i, 2); 
                
                pstmt.setString(1, dateStr);
                pstmt.setString(2, studentId);
                pstmt.setString(3, status);
                pstmt.addBatch(); // Batch execution for efficiency
            }

            pstmt.executeBatch();
            conn.commit(); // Commit transaction
            
            JOptionPane.showMessageDialog(frame, "Attendance submitted successfully for " + dateStr + "!", "Success", JOptionPane.INFORMATION_MESSAGE);
            
        } catch (SQLException e) {
            JOptionPane.showMessageDialog(frame, "Error saving attendance log to DB: " + e.getMessage(), "DB Error", JOptionPane.ERROR_MESSAGE);
            // Attempt rollback on error
            try (Connection conn = getConnection()) {
                if (conn != null) conn.rollback(); 
            } catch (SQLException rollbackEx) {
                // Log rollback error
            }
        }
    }

    /** Deletes the currently selected student and all associated attendance records. */
    private void deleteSelectedStudent() {
        int selectedRow = studentTable.getSelectedRow();
        
        if (selectedRow == -1) {
            JOptionPane.showMessageDialog(frame, "Please select a student from the table to delete.", "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        String studentId = (String) tableModel.getValueAt(selectedRow, 0);
        String studentName = (String) tableModel.getValueAt(selectedRow, 1);
        
        int confirm = JOptionPane.showConfirmDialog(
            frame, 
            "Are you sure you want to delete student:\nID: " + studentId + " | Name: " + studentName + 
            "\n\n(This will also delete all their attendance records!)",
            "Confirm Deletion",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE
        );

        if (confirm == JOptionPane.YES_OPTION) {
            try (Connection conn = getConnection()) {
                conn.setAutoCommit(false); // Start transaction for safety

                // Because of ON DELETE CASCADE in initializeDatabase(), 
                // deleting the student should automatically delete log entries.
                String deleteStudentSql = "DELETE FROM students WHERE student_id = ?";
                try (PreparedStatement pstmt = conn.prepareStatement(deleteStudentSql)) {
                    pstmt.setString(1, studentId);
                    int rowsDeleted = pstmt.executeUpdate();
                    
                    if (rowsDeleted > 0) {
                        conn.commit(); // Commit the transaction
                        JOptionPane.showMessageDialog(frame, "Student " + studentId + " (" + studentName + ") deleted successfully.", "Success", JOptionPane.INFORMATION_MESSAGE);
                        loadStudents(); // Reload the table data from the database
                    } else {
                        conn.rollback(); 
                        JOptionPane.showMessageDialog(frame, "Error: Student ID not found in the database.", "Error", JOptionPane.ERROR_MESSAGE);
                    }
                }
            } catch (SQLException e) {
                JOptionPane.showMessageDialog(frame, "Database Error during deletion: " + e.getMessage(), "DB Error", JOptionPane.ERROR_MESSAGE);
                // Attempt rollback on failure
                try (Connection conn = getConnection()) { 
                    if (conn != null) conn.rollback(); 
                } catch (SQLException rollbackEx) {
                    // Ignore rollback error
                }
            }
        }
    }

    /** Displays a report of all absentees for a specific date. */
    private void showAbsentees(String dateStr) {
        if (!isValidDate(dateStr)) {
            JOptionPane.showMessageDialog(frame, "Invalid date format. Use YYYY-MM-DD.", "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        StringBuilder absentees = new StringBuilder("Absentees for " + dateStr + ":\n\n");
        boolean foundAbsentees = false;

        String sql = "SELECT s.student_id, s.student_name "
                   + "FROM attendance_log a JOIN students s ON a.student_id = s.student_id "
                   + "WHERE a.attendance_date = ? AND a.status = 'A'";

        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            
            pstmt.setString(1, dateStr);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    String studentId = rs.getString("student_id");
                    String studentName = rs.getString("student_name");
                    absentees.append(String.format("ID: %s | Name: %s\n", studentId, studentName));
                    foundAbsentees = true;
                }
            }
        } catch (SQLException e) {
            JOptionPane.showMessageDialog(frame, "Error reading absentees log from DB: " + e.getMessage(), "DB Error", JOptionPane.ERROR_MESSAGE);
            return;
        }
        
        if (!foundAbsentees) {
            absentees.append("No absences recorded for this date.");
        }

        JTextArea textArea = new JTextArea(absentees.toString());
        textArea.setEditable(false);
        JScrollPane scrollPane = new JScrollPane(textArea);
        scrollPane.setPreferredSize(new Dimension(400, 300));
        
        JOptionPane.showMessageDialog(frame, scrollPane, "Absentees Report", JOptionPane.PLAIN_MESSAGE);
    }
    
    /** Displays the full attendance summary (Days Present / Total Days Marked). */
    private void showReport() {
        Map<String, Integer> attendanceCounts = new HashMap<>(); // Days Present
        Map<String, Integer> totalDaysScheduled = new HashMap<>(); // Total Days Expected

        String sql = "SELECT student_id, "
                   + "SUM(CASE WHEN status = 'P' THEN 1 ELSE 0 END) AS days_present, "
                   + "COUNT(attendance_date) AS total_days_marked "
                   + "FROM attendance_log GROUP BY student_id";

        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            
            while (rs.next()) {
                String studentId = rs.getString("student_id");
                attendanceCounts.put(studentId, rs.getInt("days_present"));
                totalDaysScheduled.put(studentId, rs.getInt("total_days_marked"));
            }
        } catch (SQLException e) {
            JOptionPane.showMessageDialog(frame, "Error calculating full report from DB: " + e.getMessage(), "DB Error", JOptionPane.ERROR_MESSAGE);
            return;
        }
        
        StringBuilder report = new StringBuilder("Attendance Summary:\n\n");
        // Iterate through all students currently loaded in the table model (to include students with 0 records)
        for (int i = 0; i < tableModel.getRowCount(); i++) {
            String studentId = (String) tableModel.getValueAt(i, 0);
            String studentName = (String) tableModel.getValueAt(i, 1);
            int daysPresent = attendanceCounts.getOrDefault(studentId, 0);
            int totalDays = totalDaysScheduled.getOrDefault(studentId, 0);
            
            String percentage = (totalDays > 0) ? String.format("%.2f%%", (double) daysPresent / totalDays * 100) : "N/A";
            
            report.append(String.format("ID: %s | Name: %s | Days Present: %d/%d | Percentage: %s\n", 
                                         studentId, studentName, daysPresent, totalDays, percentage));
        }

        JTextArea textArea = new JTextArea(report.toString());
        textArea.setEditable(false);
        JScrollPane scrollPane = new JScrollPane(textArea);
        scrollPane.setPreferredSize(new Dimension(500, 400)); // Increased size for better report view
        
        JOptionPane.showMessageDialog(frame, scrollPane, "Full Attendance Report", JOptionPane.PLAIN_MESSAGE);
    }
    
    /** Shows a dialog for adding a single new student. */
    private void addStudentDialog() {
        JTextField idField = new JTextField(5);
        JTextField nameField = new JTextField(20);
        
        JPanel panel = new JPanel(new GridLayout(0, 1));
        panel.add(new JLabel("Student ID: (e.g., S004)"));
        panel.add(idField);
        panel.add(new JLabel("Student Name:"));
        panel.add(nameField);

        int result = JOptionPane.showConfirmDialog(frame, panel, "Add New Student", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        
        if (result == JOptionPane.OK_OPTION) {
            String id = idField.getText().trim();
            String name = nameField.getText().trim();
            
            if (id.isEmpty() || name.isEmpty()) {
                JOptionPane.showMessageDialog(frame, "ID and Name cannot be empty.", "Error", JOptionPane.ERROR_MESSAGE);
                return;
            }

            try (Connection conn = getConnection()) {
                insertStudent(conn, id, name);
                JOptionPane.showMessageDialog(frame, "Student added successfully!", "Success", JOptionPane.INFORMATION_MESSAGE);
                loadStudents(); // Reload table to show new student
            } catch (SQLException e) {
                JOptionPane.showMessageDialog(frame, "Error adding student. Check if ID already exists: " + e.getMessage(), "DB Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    /** Simple validation for the date format. */
    private boolean isValidDate(String dateStr) {
        try {
            LocalDate.parse(dateStr, DATE_FORMAT);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
    
    // =========================================================================
    // ⬇️ RENDERER & EDITOR CLASSES for JTable ⬇️
    // =========================================================================

    /** * Custom TableCellRenderer to display JRadioButtons in the Attendance column.
     * This component handles how the cell LOOKS (Present/Absent radio buttons).
     */
    private static class RadioButtonRenderer extends JPanel implements TableCellRenderer {
        private JRadioButton presentButton;
        private JRadioButton absentButton;
        private ButtonGroup group;

        public RadioButtonRenderer() {
            // Use FlowLayout to center the radio buttons
            setLayout(new FlowLayout(FlowLayout.CENTER, 5, 0));
            setOpaque(true);
            
            presentButton = new JRadioButton("P");
            absentButton = new JRadioButton("A");
            
            group = new ButtonGroup();
            group.add(presentButton);
            group.add(absentButton);
            
            add(presentButton);
            add(absentButton);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            // Set background based on selection status
            if (isSelected) {
                setBackground(table.getSelectionBackground());
            } else {
                setBackground(table.getBackground());
            }

            // Set the correct radio button based on the cell value ("P" or "A")
            if (value != null && value.equals("P")) {
                presentButton.setSelected(true);
            } else if (value != null && value.equals("A")) {
                absentButton.setSelected(true);
            } else {
                group.clearSelection();
            }
            return this;
        }
    }

    /** * Custom TableCellEditor to allow editing of the Attendance status using JRadioButtons.
     * This component handles how the cell BEHAVES (allowing interaction).
     */
    private static class RadioButtonEditor extends AbstractCellEditor implements TableCellEditor, ActionListener {
        private JPanel panel;
        private JRadioButton presentButton;
        private JRadioButton absentButton;
        private ButtonGroup group;
        private String currentValue;

        public RadioButtonEditor(JCheckBox checkBox) {
            panel = new JPanel(new FlowLayout(FlowLayout.CENTER, 5, 0));
            
            presentButton = new JRadioButton("P");
            absentButton = new JRadioButton("A");
            
            group = new ButtonGroup();
            group.add(presentButton);
            group.add(absentButton);
            
            // Listeners trigger editingStopped when a radio button is clicked
            presentButton.addActionListener(this);
            absentButton.addActionListener(this);
            
            panel.add(presentButton);
            panel.add(absentButton);
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row, int column) {
            // Set the state of the buttons when editing starts
            if (value != null && value.equals("P")) {
                presentButton.setSelected(true);
            } else if (value != null && value.equals("A")) {
                absentButton.setSelected(true);
            } else {
                group.clearSelection();
            }
            currentValue = (String) value;
            return panel;
        }

        @Override
        public Object getCellEditorValue() {
            // Return the selected value when editing stops
            if (presentButton.isSelected()) {
                return "P";
            } else if (absentButton.isSelected()) {
                return "A";
            }
            return currentValue; // Should not happen if a selection is made
        }

        @Override
        public boolean isCellEditable(EventObject anEvent) {
            return true;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            // Stop editing immediately after a button is clicked
            fireEditingStopped();
        }
    }
}
