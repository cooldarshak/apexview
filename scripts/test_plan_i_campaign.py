import collections
import unittest
import plan_i_campaign as campaign
import rust_feed_benchmark as rust

class CampaignTest(unittest.TestCase):
    def test_complete_inventory(self):
        jobs=campaign.inventory()
        self.assertEqual(len(jobs),len({j["id"] for j in jobs}))
        self.assertEqual({0,1,4,8},{j["feeds"] for j in jobs})
        self.assertEqual(7794,sum(len(rust.cases(j)) for j in jobs))
        self.assertTrue(all(x[3] in campaign.VIDEO_FEEDS for x in campaign.HISTORICAL))
        self.assertEqual(44,len(rust.VARIANTS))
        self.assertEqual(122,len(rust.ALL_VARIANTS))
        for stage in campaign.STAGES:
            rows=[j for j in jobs if campaign.stage(j)==stage]
            matrix=campaign.chunks(rows)["include"]
            self.assertLessEqual(len(matrix),256)
            self.assertEqual(collections.Counter(j["id"] for j in rows),
                collections.Counter(k for w in matrix for k in w["jobs"]))
        for j in jobs:
            cs=rust.cases(j)
            if j["kind"]=="repeat":
                self.assertEqual(12,len(cs))
                for n in range(1,7):
                    self.assertEqual([j["control_variant"],j["selected_variant"]][::(-1 if n%2==0 else 1)],
                                     [c["variant"] for c in cs if c["block"]==n])
            elif j["kind"]=="endurance":
                self.assertEqual(2,len(cs))
                self.assertTrue(all(rust.phase_ms(j,c)==300000 for c in cs))
        for profile in rust.PROOF_PROFILES:
            self.assertEqual(set(rust.ALL_VARIANTS),{c["variant"] for j in jobs
                if j["profile_id"]==profile and j["kind"]=="screen" for c in rust.cases(j)})
        self.assertEqual(26,len(campaign.HISTORICAL))
    def test_trace_fail_closed(self):
        with self.assertRaises(ValueError):campaign.trace_metrics([],"MAP")
        lines=["PLAN_I_END phase=1x owners=0 elapsedNs=1 physicalPresent=UNAVAILABLE",
               "PLAN_I_END phase=15x owners=0 elapsedNs=1 physicalPresent=UNAVAILABLE"]
        self.assertEqual("UNAVAILABLE",campaign.trace_metrics(lines,"OFF")["physical_display"])
        with self.assertRaises(ValueError):campaign.trace_metrics(lines,"MAP")
