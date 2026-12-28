
import psycopg
from getpass import getpass

# PostgreSQL connection settings
DB_CONFIG = {
    "host": "localhost",
    "port": 5432,
    "dbname": "har_database",
    "user": "postgres",
    "password": getpass("Enter your PostgreSQL password: ")
}

try:
    with psycopg.connect(**DB_CONFIG) as conn:
        with conn.cursor() as cur:
            cur.execute("SELECT version();")
            version = cur.fetchone()

            print("\nConnected to PostgreSQL successfully!")
            print("Database: har_database")
            print("Server:", version[0].split(",")[0])

except Exception as error:
    print("\nDatabase connection failed!")
    print(error)
