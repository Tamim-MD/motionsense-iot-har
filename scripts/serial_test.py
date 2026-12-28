
import serial
import time

# Connect to ESP32
esp32 = serial.Serial("COM12", 115200, timeout=1)

# Allow the connection to initialize
time.sleep(2)

print("Connected to ESP32!")
print("Receiving sensor data...")

try:
    while True:
        line = esp32.readline().decode("utf-8", errors="ignore").strip()

        if line:
            values = line.split(",")

            if len(values) == 3:
                try:
                    x, y, z = map(float, values)
                    print(f"X: {x:7.2f} | Y: {y:7.2f} | Z: {z:7.2f}")
                except ValueError:
                    pass

except KeyboardInterrupt:
    print("\nStopping sensor reading...")

finally:
    esp32.close()
    print("Serial connection closed.")
