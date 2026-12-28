# MotionSense
### IoT-Based Human Activity Recognition

An end-to-end IoT Human Activity Recognition (HAR) system built using an ESP32, ADXL345 three-axis accelerometer, and a Random Forest machine learning classifier.

MotionSense recognizes three human activities — **Sitting, Standing, and Walking** — using accelerometer measurements. Sensor data is processed in Python, activity predictions are stored in PostgreSQL, and results are visualized through a Java Swing desktop dashboard.

The project integrates hardware sensing, machine learning, real-time data processing, database management, and desktop application development into one IoT system.

**Author:** [MD Tamim](https://github.com/Tamim-MD)

---

## Table of Contents

- [Project Overview](#project-overview)
- [Project Demonstration](#project-demonstration)
- [System Architecture](#system-architecture)
- [Features](#features)
- [Hardware Components](#hardware-components)
- [Software and Technologies](#software-and-technologies)
- [Machine Learning Pipeline](#machine-learning-pipeline)
- [Project Structure](#project-structure)
- [System Requirements](#system-requirements)
- [Installation and Setup](#installation-and-setup)
- [Running the System](#running-the-system)
- [Database Structure](#database-structure)
- [Current Limitations](#current-limitations)
- [Future Improvements](#future-improvements)
- [Author](#author)

---

## Project Overview

Human Activity Recognition (HAR) is the process of identifying human physical activities using sensor data. It has applications in smart homes, healthcare monitoring, fitness tracking, assisted living, and context-aware computing.

MotionSense implements a prototype IoT-based HAR system that collects motion data from an ADXL345 accelerometer connected to an ESP32 microcontroller.

The ESP32 transmits acceleration measurements to a computer through USB Serial communication. Python receives the incoming sensor data using PySerial, processes it, extracts statistical features, and uses a trained Random Forest model to predict the current activity.

The predicted activity and its confidence score are stored in a PostgreSQL database. A Java Swing desktop dashboard retrieves and visualizes the recorded information.

### Supported Activities

| Activity | Description |
|---|---|
| Sitting | Detects a stationary sitting posture |
| Standing | Detects a stationary standing posture |
| Walking | Detects walking motion |

---

## Project Demonstration

Watch the MotionSense project demonstration:

[**MotionSense — Project Demo (Google Drive)**](https://drive.google.com/file/d/1gkt44d3VwOYw9JT9x12vRxM_8eROw-PL/view)

---

## System Architecture

The system consists of five main stages:

1. **Sensor Data Collection:** The ADXL345 measures acceleration along the X, Y, and Z axes.
2. **Microcontroller Processing:** The ESP32 reads the sensor measurements and transmits them through USB Serial.
3. **Machine Learning Inference:** Python receives and processes the sensor data, extracts features, and predicts human activity using a trained Random Forest model.
4. **Database Storage:** Activity predictions and confidence scores are stored in PostgreSQL.
5. **Visualization:** A Java Swing dashboard retrieves the stored information and displays activity monitoring results.

### Architecture Diagram

![MotionSense System Architecture](docs/images/iot_har_system_architecture.png)

---

## Features

- Real-time accelerometer data acquisition.
- ESP32-based sensor integration.
- Three-axis motion monitoring.
- USB Serial communication between ESP32 and computer.
- Python-based sensor data collection using PySerial.
- CSV-based sensor dataset generation.
- Sliding-window data segmentation.
- Statistical feature extraction.
- Random Forest-based activity classification.
- Prediction confidence estimation.
- Prediction smoothing using recent results.
- PostgreSQL database integration.
- Java Swing desktop monitoring dashboard.
- Activity distribution and prediction history visualization.

---

## Hardware Components

| Component | Purpose |
|---|---|
| ESP32 Development Board | Reads sensor measurements and transmits data |
| ADXL345 Accelerometer | Measures acceleration along three axes |
| USB Cable | Connects ESP32 to the computer |
| Jumper Wires | Connects the sensor to the ESP32 |

### Hardware Communication

The ADXL345 communicates with the ESP32 using the I2C protocol.

The ESP32 transmits acceleration measurements to the computer through USB Serial communication at **115200 baud**.

The Python application receives the transmitted measurements using the PySerial library.

**Note:** The ESP32 firmware is not included in this repository. The hardware setup requires an ESP32 that is already configured to read the ADXL345 sensor and transmit its X, Y, and Z acceleration measurements through USB Serial.

---

## Software and Technologies

| Technology | Purpose |
|---|---|
| Python | Sensor data collection, processing, and machine learning inference |
| NumPy | Numerical operations |
| Pandas | Dataset processing |
| Scikit-learn | Random Forest classification |
| Joblib | Saving and loading the trained model |
| PySerial | USB Serial communication |
| PostgreSQL | Storing activity predictions |
| Psycopg | Python-to-PostgreSQL communication |
| Java | Desktop application development |
| Java Swing | Graphical user interface |
| JDBC | Java-to-PostgreSQL connectivity |
| Maven | Java project dependency management |
| ESP32 | Microcontroller |
| ADXL345 | Three-axis accelerometer |

---

## Machine Learning Pipeline

MotionSense uses a supervised machine learning approach to classify human activities based on accelerometer measurements.

### 1. Data Acquisition

The ADXL345 provides acceleration measurements along three axes:

- X-axis
- Y-axis
- Z-axis

The ESP32 transmits the sensor measurements to the computer through USB Serial.

Python receives the incoming measurements using PySerial and saves the collected readings into CSV files with corresponding activity labels.

The collected dataset is then used for feature extraction and model training.

### 2. Sliding Window Segmentation

The incoming sensor data is divided into overlapping windows.

| Parameter | Value |
|---|---:|
| Window Size | 150 samples |
| Window Stride | 75 samples |
| Overlap | 50% |
| Observed Sampling Frequency | Approximately 45.5 Hz |

Each window represents a short segment of motion data used for activity classification.

### 3. Feature Extraction

Six statistical features are extracted from each acceleration axis:

1. Mean
2. Standard Deviation
3. Minimum
4. Maximum
5. Median
6. Root Mean Square (RMS)

Since the system uses three acceleration axes, the total number of extracted features is:

**6 features × 3 axes = 18 features per window**

### 4. Activity Classification

A Random Forest classifier is trained using the extracted features and corresponding activity labels.

The trained model is saved and loaded during real-time inference.

**Deployed model:**

`models/adxl345_har_model.joblib`

The model predicts one of the three supported activities:

- Sitting
- Standing
- Walking

### 5. Prediction Smoothing

To reduce sudden fluctuations in predictions, the system uses the most recent five predictions for smoothing.

The classifier also provides a confidence score for the predicted class.

The confidence score represents the model's predicted probability for the selected class. It should not be interpreted as the overall accuracy of the system.

---

## Project Structure

```text
MotionSense/
│
├── data/
│   └── adxl345_final_dataset.csv
│
├── docs/
│   ├── demo/
│   ├── images/
│   │   └── iot_har_system_architecture.png
│   └── ppt/
│       └── HAR_Presentation.pptx
│
├── models/
│   └── adxl345_har_model.joblib
│
├── scripts/
│   ├── collect_data.py
│   ├── collect_standing.py
│   ├── live_predict_adxl345.py
│   ├── serial_test.py
│   └── test_database.py
│
├── har_dashboard/
│   ├── pom.xml
│   └── src/
│       └── main/
│           └── java/
│               └── com/
│                   └── har/
│                       ├── DatabaseConnection.java
│                       └── HarDashboard.java
│
├── .gitignore
├── requirements.txt
└── README.md
```

---

## System Requirements

Before running MotionSense, make sure the following software is installed:

- Python 3.10 or later
- Java 21 or later
- Maven
- PostgreSQL
- ESP32 USB drivers, if required by your operating system

### Hardware Requirements

- ESP32 development board
- ADXL345 accelerometer
- USB cable
- Jumper wires

---

## Installation and Setup

### 1. Clone the Repository

```bash
git clone https://github.com/Tamim-MD/motionsense-iot-har.git
cd motionsense-iot-har
```

### 2. Set Up the Python Environment

Create a virtual environment:

```bash
python -m venv venv
```

Activate it.

**Windows:**

```bash
venv\Scripts\activate
```

**Linux / macOS:**

```bash
source venv/bin/activate
```

Install the required dependencies:

```bash
pip install -r requirements.txt
```

### 3. Connect the ESP32 and ADXL345

1. Connect the ADXL345 to the ESP32 using I2C.
2. Connect the ESP32 to your computer using USB.
3. Make sure the ESP32 is running firmware that reads the ADXL345 and transmits X, Y, and Z acceleration measurements through USB Serial.
4. Identify the correct serial port assigned to the ESP32.

**Note:** The ESP32 firmware is not included in this repository. The Python application receives the serial data using PySerial.

### 4. Configure PostgreSQL

Create the project database:

```sql
CREATE DATABASE har_database;
```

Connect to the `har_database` database and create the activity records table:

```sql
CREATE TABLE activity_records (
    id SERIAL PRIMARY KEY,
    activity VARCHAR(50) NOT NULL,
    confidence FLOAT,
    recorded_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
```

Make sure PostgreSQL is running before starting the Python inference application.

Update the database connection settings in the application if your local PostgreSQL configuration differs.

### 5. Configure the Serial Port

Open the real-time inference script:

`scripts/live_predict_adxl345.py`

Verify the serial port configuration.

For example:

```python
SERIAL_PORT = "COM12"
BAUD_RATE = 115200
```

Change `COM12` to the port assigned to your ESP32.

---

## Running the System

The components should be started in the following order.

### Step 1: Start PostgreSQL

Make sure the PostgreSQL database service is running and the `har_database` database is available.

### Step 2: Connect the Hardware

Connect the ADXL345 to the ESP32 and connect the ESP32 to your computer through USB.

Make sure the ESP32 is transmitting acceleration measurements through the serial connection.

### Step 3: Start Real-Time Inference

Activate your Python virtual environment and run:

```bash
python scripts/live_predict_adxl345.py
```

The application will:

- Read incoming accelerometer measurements.
- Maintain a sliding window of sensor data.
- Extract statistical features.
- Load the trained Random Forest model.
- Predict the current activity.
- Calculate prediction confidence.
- Smooth recent predictions.
- Store the results in PostgreSQL.

### Step 4: Launch the Java Dashboard

Open the Java project:

```bash
cd har_dashboard
```

Build the project:

```bash
mvn clean package
```

After building, open the project in your Java IDE and run the `HarDashboard.java` class.

The dashboard connects to PostgreSQL and displays the recorded activity information.

---

## Database Structure

**Database:** `har_database`

**Table:** `activity_records`

| Column | Data Type | Description |
|---|---|---|
| id | SERIAL | Unique record identifier |
| activity | VARCHAR(50) | Predicted human activity |
| confidence | FLOAT | Prediction confidence |
| recorded_at | TIMESTAMP | Time when the prediction was recorded |

The Java dashboard retrieves the stored records to display activity information and monitoring statistics.

---

## Current Limitations

MotionSense is a prototype implementation, and several limitations remain:

- **Limited activity classes:** The current model recognizes only sitting, standing, and walking.
- **Dataset size and diversity:** The collected dataset is limited compared with large-scale HAR datasets.
- **Sensor placement:** Sensor orientation and placement can affect the collected acceleration patterns and classification performance.
- **Individual variation:** Differences in movement patterns between individuals may affect prediction performance.
- **Wired communication:** The current implementation uses USB Serial communication rather than wireless IoT communication.
- **Evaluation scope:** Further experiments with independent participants and different sensor placements are needed to establish generalization performance.

The current implementation is a prototype and is not intended for clinical or medical diagnosis.

---

## Future Improvements

Potential directions for extending MotionSense include:

- Collecting a larger and more diverse accelerometer dataset.
- Supporting additional human activities.
- Evaluating performance across different individuals.
- Investigating the impact of sensor placement and orientation.
- Comparing Random Forest with other machine learning approaches.
- Comparing machine learning classification with simple threshold-based methods.
- Exploring wireless communication using MQTT.
- Improving real-time monitoring and system reliability.
- Conducting more extensive model evaluation using appropriate performance metrics.

---

## Author

**MD TAMIM**

Computer Science and Engineering  
Sejong University, South Korea

GitHub: [Tamim-MD](https://github.com/Tamim-MD)

---

## Acknowledgment

This project was developed as an individual IoT project, combining embedded hardware, machine learning, database systems, and desktop application development.

**MotionSense — Connecting sensor data with intelligent activity recognition.**