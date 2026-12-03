import unittest
import plan_i_gpu as g
import plan_i_campaign as c
import plan_i_continuous as cont
import rust_feed_benchmark as r

class GpuProofTests(unittest.TestCase):
    def variant(self,**flags):
        return dict(mapBackend="GLES",towerBackend="GLES",**flags)
    def owner(self,role,**changes):
        x=dict.fromkeys((*g.SUM,*g.MAX),0)
        x.update(role=role,host="TEXTURE",swaps=10,drawCalls=10)
        x.update(changes)
        return x
    def parse(self,v,owners,scope="BOTH",changes=None):
        a={k:r.truth(v.get(f)) for f,k in g.FLAGS.items()}
        a["fineTower"]=r.truth(v.get("fineTower") and scope in ("TOWER","BOTH"))
        a.update({k:str(sum(x[f] for x in owners)) for f,k in g.SUM.items()})
        a.update({k:str(max((x[f] for x in owners),default=0)) for f,k in g.MAX.items()})
        a.update(changes or {})
        lines=["PLAN_I_GPU_OWNER "+" ".join(f"{k}={val}" for k,val in x.items()) for x in owners]
        return g.parse(lines,a,v,scope)
    def test_aggregate_cannot_hide_second_owner_fallback(self):
        v=self.variant(atlas=True,instancing=True)
        a=self.owner("map",atlas=10,instances=10)
        b=self.owner("tower",atlas=0,atlasFallback=10)
        proof=self.parse(v,[a,b])
        self.assertEqual(["tower:ATLAS_PARTIAL","tower:INSTANCING_PARTIAL"],proof["issues"])
        with self.assertRaises(ValueError):self.parse(v,[a,b],changes={"atlasFrames":"20"})
        with self.assertRaises(ValueError):self.parse(v,[a])
    def test_off_flags_and_present_qualification(self):
        v=self.variant()
        a=self.owner("map",damage=1)
        with self.assertRaises(ValueError):self.parse(v,[a],scope="MAP")
        a=self.owner("map",presentSupported=1,presentRequested=1,presentCompleted=1)
        with self.assertRaises(ValueError):self.parse(v,[a],scope="MAP")
        a["host"]="RAW_SURFACE"
        proof=self.parse(self.variant(raw=True),[a],scope="MAP")
        self.assertEqual("EGL_CLEAR_HUD_TIMESTAMP_NOT_VIDEO_SCANOUT",proof["owners"][0]["hud_present_qualification"])
    def test_priority_features_have_exact_same_session_controls(self):
        jobs=c.extended_inventory()
        shared=g.same_session_pairs(cont.sessions(jobs))
        edges=0
        for p in r.PROOF_PROFILES:
            for fps in (25,50):
                for scope in ("MAP","TOWER","BOTH"):
                    for flag,off,on in g.contrasts(scope):
                        a,b=(g.effective(r.ALL_VARIANTS[x],scope) for x in (off,on))
                        self.assertEqual([flag],[k for k in a if a[k]!=b[k]])
                        self.assertFalse(a[flag]);self.assertTrue(b[flag])
                        self.assertIn(((p,"sd576",fps,1),scope,off,on),shared)
                        edges+=1
        self.assertEqual(696,edges)
