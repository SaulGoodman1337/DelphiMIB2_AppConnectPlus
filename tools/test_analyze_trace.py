import csv
import tempfile
import unittest
from pathlib import Path
from analyze_trace import read_trace, summarize, oem_log, STAGES

class TestTrace(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path = Path(self.tmp.name)/'trace.csv'
        self.fields = ['session','protocol','frame_id','payload_bytes','post_status',*STAGES]

    def write(self, rows):
        with self.path.open('w', newline='') as f:
            w = csv.DictWriter(f, fieldnames=self.fields)
            w.writeheader(); w.writerows(rows)

    def rows(self, fps=60):
        for i in range(fps+1):
            t = round(i*1e9/fps)
            yield dict(session='run', protocol='aa', frame_id=i, payload_bytes=10000, rx_ns=t,
                       decode_start_ns=t+1000000, decode_end_ns=t+5000000,
                       copy_start_ns=t+5000000, copy_end_ns=t+6000000,
                       post_start_ns=t+6000000, post_end_ns=t+8000000,
                       ack_ns=t+9000000, post_status='ok')

    def test_rates(self):
        for fps in (30,60):
            self.write(self.rows(fps))
            s = summarize(read_trace(self.path)[('run','aa')],fps)
            self.assertEqual(s['cadence']['receive']['fps'],fps)
            self.assertEqual(s['cadence']['successful_post_return']['fps'],fps)
            self.assertAlmostEqual(s['payload_mbit_s_half_open_rx_interval'], fps*.08)
            self.assertEqual(s['timing_ms']['decode_ipc']['p95'],4)
            self.assertEqual(s['timing_ms']['receive_to_ack']['p50'],9)
            self.assertIsNone(s['cadence']['observed_presentation']['fps'])
    def test_gap_and_error(self):
        rows=list(self.rows()); del rows[3]
        rows[0]['post_status']='error'
        self.write(rows); s=summarize(read_trace(self.path)[('run','aa')],60)
        self.assertEqual(s['missing_frame_ids'],1)
        self.assertEqual(s['post_status_counts']['error'],1)
        self.assertEqual(s['cadence']['successful_post_return']['events'],59)
    def test_duplicate(self):
        rows=list(self.rows()); rows.append(rows[0]); self.write(rows)
        with self.assertRaisesRegex(ValueError,'duplicate'): read_trace(self.path)
    def test_reverse(self):
        rows=list(self.rows()); rows[0]['decode_end_ns']=0; self.write(rows)
        with self.assertRaisesRegex(ValueError,'nonmonotonic'): read_trace(self.path)
    def test_sessions(self):
        rows=list(self.rows()); other=[dict(r,session='other') for r in rows]; self.write(rows+other)
        self.assertEqual(len(read_trace(self.path)),2)
    def test_oem(self):
        self.path.write_text('showFPS() - 120 / 4000ms -> 30.0fps\nshowFPS() - 120 / 2000ms -> 60.0fps\n')
        self.assertEqual(oem_log(self.path)['aggregate_post_call_fps'],40)
    def test_oem_empty(self):
        self.path.write_text('unrelated log')
        with self.assertRaises(ValueError): oem_log(self.path)
if __name__=='__main__': unittest.main()
