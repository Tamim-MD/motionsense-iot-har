import time
import joblib
import serial
import numpy as np
import pandas as pd
import psycopg

from getpass import getpass
from pathlib import Path
from collections import deque, Counter

# 1. CONFIGURATION
BASE_DIR = Path(__file__).resolve().parent.parent
MODEL_PATH = BASE_DIR / "models" / "adxl345_har_model.joblib"
COM_PORT = "COM12"
BAUD_RATE = 115200
WINDOW_SIZE = 150
STRIDE = 75

DB_CONFIG = {
    "host": "localhost",
    "port": 5432,
    "dbname": "har_database",
    "user": "postgres",
}

# 2. LOAD MODEL
print("\nLoading ADXL345 HAR model...")
package = joblib.load(MODEL_PATH)
model = package["model"]
feature_cols = package["feature_cols"]

print("Model loaded successfully!")
print("Activities:", model.classes_)
print("Expected features:", len(feature_cols))

if len(feature_cols) != 18:
    raise ValueError("Expected 18 features. Check the saved model.")

# 3. FEATURE EXTRACTION
def extract_features(window):
    feature_values = []
    for axis in range(3):
        values = window[:, axis]
        feature_values.extend([
            np.mean(values),
            np.std(values),
            np.min(values),
            np.max(values),
            np.median(values),
            np.sqrt(np.mean(values ** 2))
        ])
    return pd.DataFrame([feature_values], columns=feature_cols)

# 4. CONNECT TO POSTGRESQL
print("\nConnecting to PostgreSQL...")
DB_CONFIG["password"] = getpass("Enter your PostgreSQL password: ")

try:
    db_connection = psycopg.connect(**DB_CONFIG)
    db_cursor = db_connection.cursor()
    print("PostgreSQL connected successfully!")
except psycopg.Error as error:
    print("Database connection error:", error)
    raise SystemExit(1)

# 5. CONNECT TO ESP32
print(f"\nConnecting to ESP32 at {COM_PORT}...")

try:
    esp32 = serial.Serial(
        port=COM_PORT,
        baudrate=BAUD_RATE,
        timeout=2
    )
    time.sleep(2)
    esp32.reset_input_buffer()
    print("ESP32 connected successfully!")
except serial.SerialException as error:
    print("Serial connection error:", error)
    db_cursor.close()
    db_connection.close()
    raise SystemExit(1)

# 6. LIVE PREDICTION + DATABASE STORAGE
sensor_buffer = deque(maxlen=WINDOW_SIZE)
recent_predictions = deque(maxlen=5)
sample_count = 0

print("\nCollecting sensor readings...")
print("Move the sensor to test the activities.")
print("Each raw prediction will be saved to har_database.")
print("Press CTRL + C to stop.\n")

try:
    while True:
        line = esp32.readline().decode("utf-8", errors="ignore").strip()
        if not line:
            continue

        # Ignore startup messages and CSV headers.
        try:
            values = [float(v.strip()) for v in line.split(",")]
            if len(values) != 3 or not np.all(np.isfinite(values)):
                continue
            x, y, z = values
        except ValueError:
            continue

        sensor_buffer.append([x, y, z])
        sample_count += 1

        if len(sensor_buffer) < WINDOW_SIZE:
            continue

        # Predict every 75 new readings.
        if (sample_count - WINDOW_SIZE) % STRIDE != 0:
            continue

        window = np.array(sensor_buffer)
        features = extract_features(window)

        probabilities = model.predict_proba(features)[0]
        predicted_index = np.argmax(probabilities)
        raw_prediction = str(model.classes_[predicted_index])
        confidence = float(probabilities[predicted_index] * 100)

        # Smooth predictions using the last five windows.
        recent_predictions.append(raw_prediction)
        stable_prediction = Counter(recent_predictions).most_common(1)[0][0]

        # Save the raw prediction with its matching confidence.
        try:
            db_cursor.execute(
                """
                INSERT INTO activity_records (activity, confidence)
                VALUES (%s, %s);
                """,
                (raw_prediction, round(confidence, 2))
            )
            db_connection.commit()
            database_status = "Saved to PostgreSQL"
        except psycopg.Error as error:
            db_connection.rollback()
            database_status = f"Database save failed: {error}"

        axis_means = np.mean(window, axis=0)
        print("----------------------------------------")
        print(
            f"Sensor means: X={axis_means[0]:.2f}, "
            f"Y={axis_means[1]:.2f}, Z={axis_means[2]:.2f}"
        )
        print(f"Raw prediction: {raw_prediction.upper()} ({confidence:.1f}%)")
        print(f"Smoothed prediction: {stable_prediction.upper()}")
        print("Class probabilities:")

        for activity, probability in zip(model.classes_, probabilities):
            print(f"  {activity:<10}: {probability * 100:.1f}%")

        print(database_status)

except KeyboardInterrupt:
    print("\nStopping live HAR system...")

finally:
    esp32.close()
    db_cursor.close()
    db_connection.close()
    print("ESP32 disconnected.")
    print("PostgreSQL connection closed.")