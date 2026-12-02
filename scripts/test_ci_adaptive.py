import unittest
import ci_adaptive as c
import rust_feed_benchmark as b
class AdaptiveTests(unittest.TestCase):
    def summary(self,tier="quick"):
        rows=[]
        for job in b.matrix(tier)["include"]:
            for case in b.cases(job):
                name=case["variant"]
                active="ACTIVE_REFERENCE" if name in ("native","off","compose") else "ACTIVE_COMBINATION"
                if name=="hybrid_gles_native":active="PARTIAL_OR_UNSUPPORTED"
                fixture="other" if name=="hybrid_gles_compose" else "x"
                fps,ram,cpu=(12,130,45) if name=="hybrid_compose_native" else (10,150,50)
                if name in ("hybrid_gles_native","hybrid_gles_compose"):fps,ram,cpu=99,10,1
                rows.append(dict(job=job,case=case,status="PASS",activation=active,fixtureSha256=fixture,metrics=dict(submitted_1x_per_s=fps,submitted_15x_per_s=fps,peak_pss_mib=ram,cpu_core_pct=cpu)))
        return dict(source="sha",research_tier=tier,errors=[],counts={"PASS":len(rows)},planned_cases=len(rows),bundle="bundle",apks={"debug":"debug"},results=rows)
    def test_only_active_matched_candidates_and_full_duration(self):
        result=c.select(self.summary(),"sha")
        self.assertEqual(36,len(result["decisions"]))
        self.assertEqual(36,len(result["jobs"]))
        job=next(j for j in result["jobs"] if j["scope"]=="BOTH")
        self.assertEqual("hybrid_compose_native",job["selected_variant"])
        trials=b.cases(job)
        self.assertEqual(12,len(trials))
        self.assertTrue(all(b.phase_ms(job,t)==30000 for t in trials))
        self.assertEqual(["native","hybrid_compose_native"],[t["variant"] for t in trials[:2]])
        self.assertEqual(["hybrid_compose_native","native"],[t["variant"] for t in trials[2:4]])
    def test_partial_screen_not_eligible(self):
        d=self.summary();d["counts"]["PASS"]-=1
        with self.assertRaisesRegex(ValueError,"incomplete screen"):c.select(d,"sha")
        d=self.summary();d["results"].pop()
        with self.assertRaisesRegex(ValueError,"missing summary inventory"):c.select(d,"sha")
    def test_focused_inventory_and_production_only_fallback(self):
        data=self.summary("focused")
        selected=c.select(data,"sha")
        self.assertEqual(12,len(selected["jobs"]))
        self.assertEqual(144,sum(len(b.cases(j)) for j in selected["jobs"]))
        self.assertTrue(all(j["control_variant"]=="compose" for j in selected["jobs"]))
        self.assertTrue(all(b.cases(j)[0]["variant"]=="compose" for j in selected["jobs"]))
        for r in data["results"]:
            if r["case"]["variant"] not in ("compose","off"):
                r["activation"]="PARTIAL_OR_UNSUPPORTED"
        selected=c.select(data,"sha")
        self.assertEqual(12,len(selected["jobs"]))
        self.assertTrue(all(j["selected_variant"] is None for j in selected["jobs"]))
        rows=[dict(job=j,case=t,status="PASS") for j in selected["jobs"] for t in b.cases(j)]
        report=dict(source="sha",research_tier="adaptive",errors=[],counts={"PASS":len(rows)},planned_cases=len(rows),bundle="bundle",apks={"debug":"debug"},results=rows,repeat_statistics=[])
        sustained=c.select_endurance(report,selected,"sha")
        self.assertEqual(10,len(sustained["jobs"]))
        self.assertTrue(all(len(b.cases(j))==1 for j in sustained["jobs"]))
        self.assertTrue(all(b.phase_ms(j,t)==300000 for j in sustained["jobs"] for t in b.cases(j)))
        native=next(r for r in data["results"] if r["case"]["variant"]=="compose" and r["job"]["fps"]==50 and r["job"]["feeds"]==4 and r["job"]["scope"]=="BOTH")
        native["activation"]="PARTIAL_OR_UNSUPPORTED"
        with self.assertRaisesRegex(ValueError,"No active compose control"):
            c.select(data,"sha")

    def test_wrong_source_rejected(self):
        with self.assertRaisesRegex(ValueError,"source"):c.select(self.summary(),"different")
    def test_endurance_requires_six_active_pairs(self):
        selected=c.select(self.summary(),"sha")
        rows=[dict(job=j,case=case,status="PASS") for j in selected["jobs"] for case in b.cases(j)]
        j=next(j for j in selected["jobs"] if j["feeds"]==8 and j["scope"]=="BOTH")
        group=[j["profile_id"],j["quality"],j["fps"],j["feeds"],j["scope"],"repeat"]
        report=dict(source="sha",research_tier="adaptive",errors=[],counts={"PASS":len(rows)},planned_cases=len(rows),bundle="bundle",apks={"debug":"debug"},results=rows,repeat_statistics=[dict(group=group,variant=j["selected_variant"],blocks=6,complete_six_blocks=True)])
        final=c.select_endurance(report,selected,"sha")
        self.assertEqual(16,len(final["jobs"]))
        self.assertEqual(17,sum(len(b.cases(j)) for j in final["jobs"]))
        self.assertTrue(all(b.phase_ms(j,case)==300000 for j in final["jobs"] for case in b.cases(j)))
