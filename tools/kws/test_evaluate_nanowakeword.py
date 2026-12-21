"""Deterministic tests for NanoWakeWord evaluation policy; no model/audio required."""
import unittest

from evaluate_nanowakeword import confusion, per_language, select_threshold


class EvaluationPolicyTest(unittest.TestCase):
    def test_threshold_is_selected_from_validation_rows(self):
        rows = [
            {"label": 1, "score": 0.91, "language": "as"},
            {"label": 1, "score": 0.82, "language": "hi"},
            {"label": 0, "score": 0.12, "language": "en"},
            {"label": 0, "score": 0.18, "language": "as"},
        ]
        threshold, metrics = select_threshold(rows)
        self.assertGreaterEqual(threshold, 0.18)
        self.assertLessEqual(threshold, 0.82)
        self.assertEqual(metrics["fp"], 0)
        self.assertEqual(metrics["fn"], 0)

    def test_rejects_validation_without_both_classes(self):
        with self.assertRaisesRegex(ValueError, "both positive wake and negative"):
            select_threshold([{"label": 1, "score": 0.8, "language": "as"}])

    def test_confusion_counts_false_activations(self):
        rows = [
            {"label": 1, "score": 0.8},
            {"label": 1, "score": 0.1},
            {"label": 0, "score": 0.9},
            {"label": 0, "score": 0.2},
        ]
        result = confusion(rows, 0.5)
        self.assertEqual((result["tp"], result["fn"], result["fp"], result["tn"]), (1, 1, 1, 1))
        self.assertEqual(result["false_positive_rate"], 0.5)

    def test_language_metrics_are_separate(self):
        rows = [
            {"label": 1, "score": 0.9, "language": "as"},
            {"label": 0, "score": 0.8, "language": "as"},
            {"label": 1, "score": 0.9, "language": "hi"},
            {"label": 0, "score": 0.1, "language": "und"},
        ]
        result = per_language(rows, 0.5)
        self.assertEqual(set(result), {"as", "hi"})
        self.assertEqual(result["as"]["fp"], 1)


if __name__ == "__main__":
    unittest.main()
