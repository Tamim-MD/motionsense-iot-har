
import serial
import time
import csv
import os

# ==========================================
# 1. ESP32 SETTINGS
# ==========================================

PORT = "COM12"
BAUD_RATE = 115200

# ==========================================
# 2. RECORDING SETTINGS
# ==========================================

RECORD_SECONDS = 180  # 3 minutes per activity

activities = ["sitting", "standing", "walking"]

filename = "adxl345_labeled_data_new.csv"

all_data = []

# ==========================================
# 3. SAVE FUNCTION
# ==========================================

def save_data():

    with open(filename, "w", newline="") as file:

        writer = csv.writer(file)

        writer.writerow([
            "activity",
            "elapsed_seconds",
            "x",
            "y",
            "z"
        ])

        writer.writerows(all_data)


# ==========================================
# 4. CONNECT TO ESP32
# ==========================================

try:

    ser = serial.Serial(PORT, BAUD_RATE, timeout=1)
    time.sleep(2)

    ser.reset_input_buffer()

    print("ESP32 connected successfully!")
    print("New data collection program ready.")

    # ======================================
    # 5. COLLECT EACH ACTIVITY
    # ======================================

    for activity in activities:

        print("\n" + "=" * 50)
        print(f"NEXT ACTIVITY: {activity.upper()}")
        print("Prepare yourself and hold the sensor")
        print("Keep the sensor in the same orientation.")
        print("=" * 50)

        input("Press ENTER when ready to start...")

        ser.reset_input_buffer()

        print(f"\nRecording {activity.upper()} for 180 seconds!")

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

            if not all(map(lambda v: abs(v) < 39.24, [x, y, z])):
                continue

            elapsed = time.time() - start_time

            all_data.append([
                activity,
                round(elapsed, 4),
                x,
                y,
                z
            ])

            count += 1

            remaining = RECORD_SECONDS - int(elapsed)

            if remaining != last_report and remaining % 10 == 0:
                print(
                    f"{activity.upper()}: "
                    f"{count} readings | "
                    f"{remaining} seconds remaining"
                )
                last_report = remaining

        print(f"\n{activity.upper()} completed!")
        print(f"Readings collected: {count}")

        # Save progress after every activity
        save_data()

        print("Progress saved successfully!")

    # ======================================
    # 6. FINAL SUMMARY
    # ======================================

    print("\n" + "=" * 50)
    print("DATA COLLECTION COMPLETED!")
    print("=" * 50)

    print("Total readings:", len(all_data))

    for activity in activities:

        activity_count = sum(
            1 for row in all_data if row[0] == activity
        )

        print(f"{activity}: {activity_count} readings")

    print(f"\nDataset saved as: {filename}")

except KeyboardInterrupt:

    print("\nRecording interrupted!")

    if all_data:
        save_data()
        print("Collected data saved successfully.")

except serial.SerialException as error:

    print("Serial connection error:", error)

finally:

    if "ser" in locals() and ser.is_open:
        ser.close()
        print("ESP32 disconnected.")
