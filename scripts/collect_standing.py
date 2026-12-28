
import serial
import time
import csv
from pathlib import Path

# ==========================================
# ESP32 SETTINGS
# ==========================================

PORT = "COM12"
BAUD_RATE = 115200

# Record standing for 3 minutes
RECORD_SECONDS = 180

# Save in hardware_data folder
BASE_DIR = Path(__file__).resolve().parent.parent
OUTPUT_FILE = BASE_DIR / "data" / "standing_new.csv"

all_data = []

try:
    # Connect to ESP32
    ser = serial.Serial(PORT, BAUD_RATE, timeout=1)
    time.sleep(2)
    ser.reset_input_buffer()

    print("ESP32 connected successfully!")
    print("\nSTANDING DATA COLLECTION")
    print("1. Hold the sensor in your chosen demonstration position.")
    print("2. Stand naturally and remain in that position.")
    print("3. Keep the sensor orientation consistent.")
    print("4. Avoid deliberately shaking or rotating it.")

    input("\nPress ENTER when you are ready...")

    ser.reset_input_buffer()

    print("\nRecording standing for 180 seconds...")

    start_time = time.time()
    count = 0
    last_report = -1

    while time.time() - start_time < RECORD_SECONDS:

        line = ser.readline().decode(
            "utf-8", errors="ignore"
        ).strip()

        values = line.split(",")

        if len(values) != 3:
            continue

        try:
            x, y, z = map(float, values)
        except ValueError:
            continue

        # Ignore physically impossible readings
        if not all(abs(v) <= 39.24 for v in [x, y, z]):
            continue

        elapsed = time.time() - start_time

        all_data.append([
            "standing",
            round(elapsed, 4),
            x, y, z
        ])

        count += 1

        remaining = RECORD_SECONDS - int(elapsed)

        if remaining != last_report and remaining % 10 == 0:
            print(
                f"Standing: {count} readings | "
                f"{remaining} seconds remaining"
            )
            last_report = remaining

    # Save the collected data
    OUTPUT_FILE.parent.mkdir(parents=True, exist_ok=True)

    with open(OUTPUT_FILE, "w", newline="") as file:

        writer = csv.writer(file)

        writer.writerow([
            "activity",
            "elapsed_seconds",
            "x",
            "y",
            "z"
        ])

        writer.writerows(all_data)

    print("\nSTANDING COLLECTION COMPLETED!")
    print("Total readings:", count)
    print("Saved to:", OUTPUT_FILE)

except KeyboardInterrupt:
    print("\nRecording interrupted.")

except serial.SerialException as error:
    print("ESP32 connection error:", error)

finally:
    if "ser" in locals() and ser.is_open:
        ser.close()
        print("ESP32 disconnected.")
