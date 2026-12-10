//! Experimental draw-owned projection/damping. Fixed driver slots belong to one
//! immutable roster; replace the owner on session/roster or projection changes.
//! Timing sampling, labels, and platform presentation are deliberately separate.
pub const MAX_DRIVERS: usize = 32;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Projection {
    pub cos: f32,
    pub sin: f32,
    pub scale: f32,
    pub left: f32,
    pub top: f32,
    pub min_x: f32,
    pub max_y: f32,
}
impl Projection {
    fn valid(self) -> bool {
        [self.cos,self.sin,self.scale,self.left,self.top,self.min_x,self.max_y]
            .iter().all(|v|v.is_finite()) && self.scale>0.0
    }
    fn project(self,x:f32,y:f32)->(f32,f32) {
        let rx=x*self.cos-y*self.sin;
        let ry=x*self.sin+y*self.cos;
        (self.left+(rx-self.min_x)*self.scale,self.top+(self.max_y-ry)*self.scale)
    }
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Input {
    pub slot: u8,
    pub active: bool,
    pub x: f32,
    pub y: f32,
}
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Command {
    pub slot: u8,
    pub x: f32,
    pub y: f32,
}
#[derive(Clone, Copy)]
struct Point {
    x:f32,y:f32,raw_x:f32,raw_y:f32,time:i64,frame:u64,
}
pub struct PoseOwner {
    projection:Projection,
    points:[Option<Point>;MAX_DRIVERS],
    last_time:Option<i64>,
    epoch:u64,
    frame:u64,
}
impl PoseOwner {
    pub fn new(projection:Projection)->Option<Self> {
        projection.valid().then_some(Self {
            projection,points:[None;MAX_DRIVERS],last_time:None,epoch:0,frame:0,
        })
    }
    /// Commands follow active input order. Validate the entire batch before
    /// advancing any retained state or modifying the caller's leased output.
    pub fn frame(&mut self,time:i64,epoch:u64,max_lag:f32,inputs:&[Input],
                 output:&mut [Command])->Option<usize> {
        if time<0 || !max_lag.is_finite() || max_lag<0.0 || inputs.len()>MAX_DRIVERS {
            return None;
        }
        let mut seen=0u32;
        let mut projected=[Command::default();MAX_DRIVERS];
        let mut n=0;
        for i in inputs {
            let mask=1u32.checked_shl(u32::from(i.slot))?;
            if seen&mask!=0 {return None;}
            seen|=mask;
            if !i.active {continue;}
            let (x,y)=self.projection.project(i.x,i.y);
            if !x.is_finite()||!y.is_finite(){return None;}
            projected[n]=Command{slot:i.slot,x,y};n+=1;
        }
        if output.len()<n {return None;}
        let frame=self.frame.checked_add(1)?;
        if self.epoch!=epoch || self.last_time.is_some_and(|prior|time<prior||time-prior>350) {
            self.points.fill(None);
        }
        // All continuous slots share the same previous frame time. Compute
        // the exponential once, exactly as the Kotlin draw owner.
        let dt=self.last_time.map_or(0,|prior|time-prior);
        let alpha=if (1..=350).contains(&dt) && max_lag>0.0 {
            (1.0-(-(dt as f64)/32.0).exp()) as f32
        } else {0.0};
        for (dst,raw) in output.iter_mut().zip(&projected[..n]) {
            let slot=usize::from(raw.slot);
            let (mut x,mut y)=(raw.x,raw.y);
            if let Some(old)=self.points[slot].filter(|p|p.frame==self.frame) {
                let dt=time-old.time;
                if (1..=350).contains(&dt)&&max_lag>0.0 {
                    let sx=old.x+(x-old.x)*alpha;
                    let sy=old.y+(y-old.y)*alpha;
                    let dx=sx-x;let dy=sy-y;
                    let lag=(dx*dx+dy*dy).sqrt();
                    // Extremely large finite input can overflow a subtraction;
                    // snap instead of propagating a non-finite draw command.
                    if lag.is_finite() {
                        let scale=if lag>max_lag {max_lag/lag}else{1.0};
                        x+=dx*scale;y+=dy*scale;
                    }
                } else if dt==0 && x==old.raw_x && y==old.raw_y {
                    x=old.x;y=old.y;
                }
            }
            self.points[slot]=Some(Point{x,y,raw_x:raw.x,raw_y:raw.y,time,frame});
            *dst=Command{slot:raw.slot,x,y};
        }
        self.frame=frame;self.epoch=epoch;self.last_time=Some(time);
        Some(n)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn projection()->Projection {
        Projection{cos:0.0,sin:1.0,scale:2.0,left:10.0,top:20.0,min_x:-5.0,max_y:30.0}
    }
    fn input(slot:u8,x:f32,y:f32)->Input {Input{slot,active:true,x,y}}
    #[test]
    fn exact_transform_and_continuous_damping() {
        let mut owner=PoseOwner::new(projection()).unwrap();
        let mut out=[Command::default();MAX_DRIVERS];
        assert_eq!(owner.frame(100,1,1.5,&[input(3,10.0,4.0)],&mut out),Some(1));
        assert_eq!(out[0],Command{slot:3,x:12.0,y:60.0});
        owner.frame(116,1,1.5,&[input(3,20.0,4.0)],&mut out).unwrap();
        assert_eq!(out[0],Command{slot:3,x:12.0,y:41.5});
        owner.frame(116,1,1.5,&[input(3,20.0,4.0)],&mut out).unwrap();
        assert_eq!(out[0].y,41.5);
        owner.frame(116,1,1.5,&[input(3,21.0,4.0)],&mut out).unwrap();
        assert_eq!(out[0].y,38.0);
    }
    #[test]
    fn ordering_retirement_seek_epoch_and_gap_snap() {
        let mut owner=PoseOwner::new(projection()).unwrap();
        let mut out=[Command::default();MAX_DRIVERS];
        owner.frame(100,1,1.5,&[input(7,10.0,4.0),input(1,10.0,4.0)],&mut out).unwrap();
        assert_eq!([out[0].slot,out[1].slot],[7,1]);
        let inactive=Input{active:false,..input(7,0.0,0.0)};
        assert_eq!(owner.frame(116,1,1.5,&[inactive],&mut out),Some(0));
        for (time,epoch,x) in [(132,1,20.0),(130,1,21.0),(140,2,22.0),(491,2,23.0)] {
            owner.frame(time,epoch,1.5,&[input(7,x,4.0)],&mut out).unwrap();
            assert_eq!(out[0].y,20.0+(30.0-x)*2.0);
        }
    }
    #[test]
    fn invalid_batch_does_not_advance_owner_or_write_output() {
        let mut owner=PoseOwner::new(projection()).unwrap();
        let mut out=[Command::default();MAX_DRIVERS];
        let good=input(2,10.0,4.0);
        owner.frame(100,1,1.5,&[good],&mut out).unwrap();
        let prior=out;
        for bad in [vec![good,good],vec![input(32,0.0,0.0)],vec![input(1,f32::NAN,0.0)]] {
            assert_eq!(owner.frame(999,2,1.5,&bad,&mut out),None);
            assert_eq!(out,prior);
        }
        assert_eq!(owner.frame(999,2,1.5,&[good],&mut []),None);
        owner.frame(116,1,1.5,&[input(2,20.0,4.0)],&mut out).unwrap();
        assert_eq!(out[0].y,41.5);
    }
}
