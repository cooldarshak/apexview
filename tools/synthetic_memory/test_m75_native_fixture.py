import struct
import unittest
from m75_native_fixture import boxes, split_mp4, positions, CASES

def box(kind, content=b''):
    return struct.pack(">I4s",len(content)+8,kind)+content

class NativeFixtureTests(unittest.TestCase):
    def test_split_independent_gops(self):
        init = box(b'ftyp')+box(b'moov',b'cfg')
        a = box(b'moof',b'a')+box(b'mdat',b'1')
        b = box(b'moof',b'b')+box(b'mdat',b'2')
        self.assertEqual(split_mp4(init+a+b+box(b'mfra')),(init,[a,b]))

    def test_bad_fragments_fail_closed(self):
        init = box(b'ftyp')+box(b'moov')
        a=box(b'moof')+box(b'mdat')
        for bad in (init+a,init+a+box(b'moof'),init+a+a[:-1],init+a+box(b'free')+a,
                    box(b'moov')+a+a,init+a+box(b'mdat')+a):
            with self.assertRaises(ValueError):
                split_mp4(bad)

    def test_box_bounds(self):
        for bad in (b'123',struct.pack(">I4s",0,b'mdat'),struct.pack(">I4s",100,b'mdat'),
                    struct.pack(">I4s",1,b'mdat')):
            with self.assertRaises(ValueError):
                list(boxes(bad))

    def test_selected_rectangles_disjoint_and_in_bounds(self):
        for _,(n,c,r,mixed) in CASES.items():
            rects = positions(n,c,r,mixed)
            self.assertEqual(len(rects),n)
            for i,(x,y,w,h) in enumerate(rects):
                self.assertLessEqual(x+w,c*128)
                self.assertLessEqual(y+h,r*64)
                for a,b,u,v in rects[i+1:]:
                    self.assertTrue(x+w<=a or a+u<=x or y+h<=b or b+v<=y)
        with self.assertRaises(ValueError):
            positions(8,2,4,True)

    def test_expected_area(self):
        self.assertEqual(3*4*128*64/(4*4*128*64),.75)
        self.assertEqual(sum(w*h for _,_,w,h in positions(8,3,4,True)),11*128*64)
        self.assertEqual(sum(w*h for _,_,w,h in positions(4,2,4,True)),7*128*64)

if __name__=="__main__":
    unittest.main()
