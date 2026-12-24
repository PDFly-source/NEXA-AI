#!/usr/bin/env python3
"""Export Ultralytics YOLO26n pretrained weights to Google LiteRT INT8 (.tflite).

Requires: pip install "ultralytics[export-litert]"
Note: Ultralytics YOLO26 models are distributed under AGPL-3.0 and Ultralytics Enterprise License.
"""
from ultralytics import YOLO

def main() -> None:
    model = YOLO("yolo26n.pt")
    exported_path = model.export(format="litert", quantize=8, imgsz=640)
    print(f"Exported YOLO26n INT8 LiteRT model to: {exported_path}")
    metrics = model.val(data="coco8.yaml")
    print(f"Validation mAP50-95: {metrics.box.map:.4f}")

if __name__ == "__main__":
    main()
