package com.har;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Scanner;
public class DatabaseConnection {

    private static final String URL =
            "jdbc:postgresql://localhost:5432/har_database";

    private static final String USER = "postgres";

    public static Connection connect(String password) throws SQLException {
        return DriverManager.getConnection(URL, USER, password);
    }

    public static void main(String[] args) {

        try (Scanner scanner = new Scanner(System.in)) {

            System.out.print("Enter PostgreSQL password: ");
            String password = scanner.nextLine();

            try (Connection connection = connect(password)) {

                System.out.println("\nPostgreSQL connected successfully!");
                System.out.println("Database: har_database");

            } catch (SQLException e) {
                System.out.println("Connection failed: " + e.getMessage());
            }
        }
    }
}
