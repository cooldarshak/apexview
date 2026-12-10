"""Render the December 10 GrandVisor race-car / navy branding.

Produces adaptive layers, legacy square/round icons, and TV banner. The
fallback vector is traced from the supplied square image's 1280-unit mark;
optional original square/wide artwork files override the reconstruction.
Usage: python make_icon.py <res dir> <preview.png> [--square-art FILE --wide-art FILE]
Requires Pillow with FreeType variation-font support. The fallback typeface
is the bundled Montserrat (OFL), with a custom visor glyph.
"""
import argparse
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont, ImageOps

NAVY = (9, 22, 48)
WHITE = (249, 245, 233)
S = 1728
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}

# Trace of the supplied helmet-and-open-wheel car, in its original 1280-unit
# space. Tire, visor and chassis negative spaces are transparent so Android
# adaptive masks retain crisp artwork. Each record is a closed cubic path.
PATHS = (
    # Driver's helmet and its swept brow.
    (True,(629,387),(
        ((683,331),(733,327),(777,344)),((838,367),(870,425),(850,502)),
        ((848,509),(845,517),(843,522)),((797,530),(754,546),(714,571)),
        ((694,569),(672,568),(657,566)),((638,534),(624,503),(638,478)),
        ((636,505),(652,515),(679,514)),((735,511),(782,490),(801,465)),
        ((815,449),(830,431),(820,427)),((790,416),(665,428),(608,462)),
        ((601,465),(602,451),(608,440)),((627,396),(675,369),(725,372)),
        ((756,372),(778,382),(800,395)),((746,349),(687,347),(629,387)),
    )),
    # Left shoulder, cockpit, aerodynamic nose and right sidepod.
    (True,(435,619),(
        ((437,592),(462,570),(509,553)),((552,537),(586,528),(625,520)),
        ((625,524),(626,526),(626,530)),((572,541),(539,562),(524,609)),
        ((566,582),(598,578),(637,579)),((690,580),(732,584),(753,588)),
        ((782,566),(826,544),(878,541)),((900,541),(901,526),(891,503)),
        ((883,487),(876,478),(865,472)),((867,468),(867,465),(870,465)),
        ((910,468),(933,495),(954,513)),((982,535),(1041,550),(1068,567)),
        ((1000,566),(955,576),(910,603)),((882,621),(862,646),(853,668)),
        ((827,668),(794,668),(770,667)),((795,624),(833,580),(926,561)),
        ((870,556),(833,561),(799,579)),((773,593),(771,608),(738,624)),
        ((666,660),(611,707),(551,767)),((504,813),(472,859),(444,873)),
        ((422,882),(380,879),(379,851)),((377,829),(408,775),(442,723)),
        ((465,686),(489,652),(511,623)),((486,622),(459,621),(435,619)),
    )),
    # Left front wheel. Narrow inner shoulder stays navy.
    (True,(153,839),(
        ((131,803),(137,746),(145,704)),((163,632),(185,589),(234,582)),
        ((267,578),(323,582),(352,589)),((381,595),(401,619),(410,649)),
        ((408,650),(404,650),(400,650)),((391,626),(377,612),(358,609)),
        ((324,609),(300,646),(286,688)),((280,711),(278,744),(278,776)),
        ((239,774),(216,775),(193,791)),((175,804),(163,821),(153,839)),
    )),
    # Inner front suspension.
    (True,(311,781),(
        ((313,729),(325,683),(340,661)),((351,648),(369,647),(385,648)),
        ((415,650),(445,651),(471,652)),((465,659),(458,667),(451,674)),
        ((428,672),(398,670),(369,670)),((348,670),(330,714),(317,781)),
        ((315,782),(313,782),(311,781)),
    )),
    # Lower suspension on the right.
    (True,(667,705),(
        ((688,688),(694,681),(711,681)),((753,681),(805,681),(850,683)),
        ((848,691),(846,698),(843,705)),((782,705),(727,705),(667,705)),
    )),
    # Rear right wheel.
    (True,(1027,611),(
        ((1044,591),(1062,581),(1088,582)),((1131,582),(1148,614),(1148,665)),
        ((1153,719),(1145,766),(1136,785)),((1126,799),(1107,804),(1090,804)),
        ((1094,758),(1089,711),(1073,667)),((1061,639),(1045,623),(1027,611)),
    )),
    (False,(1122,632),(
        ((1129,616),(1139,630),(1140,651)),((1145,686),(1140,733),(1134,757)),
        ((1130,776),(1120,777),(1117,757)),((1109,718),(1112,659),(1122,632)),
    )),
    # Front right tire, distinct inner dark oval.
    (True,(850,798),(
        ((850,732),(864,674),(897,643)),((918,623),(939,621),(974,622)),
        ((1009,623),(1038,622),(1056,643)),((1080,668),(1088,717),(1086,773)),
        ((1084,846),(1066,899),(1048,921)),((1040,931),(1028,931),(1007,931)),
        ((986,931),(960,932),(935,931)),((945,905),(951,877),(948,851)),
        ((942,822),(919,812),(895,807)),((880,803),(864,801),(850,798)),
    )),
    (False,(1027,667),(
        ((1037,657),(1048,661),(1054,679)),((1068,716),(1069,767),(1065,812)),
        ((1062,854),(1052,889),(1040,898)),((1027,905),(1017,883),(1012,858)),
        ((1002,821),(1003,771),(1009,732)),((1013,701),(1019,678),(1027,667)),
    )),
    # Continuous front wing, with the nose notch and sculpted end plate.
    (True,(138,886),(
        ((162,850),(186,820),(211,805)),((239,789),(301,799),(372,817)),
        ((367,833),(359,853),(358,869)),((353,892),(383,907),(433,905)),
        ((480,905),(500,883),(533,855)),((553,837),(564,827),(589,825)),
        ((678,816),(742,811),(822,817)),((867,822),(909,830),(918,837)),
        ((924,842),(917,854),(911,867)),((903,888),(892,918),(883,936)),
        ((878,945),(871,943),(860,937)),((800,915),(715,920),(641,920)),
        ((568,920),(479,929),(391,922)),((304,916),(213,899),(157,894)),
        ((145,896),(131,899),(138,886)),
    )),
)
BOX = (137,335,1149,943)

def cubic_points(start, curves):
    points = [start]
    for a,b,end in curves:
        p=points[-1]
        for step in range(1,49):
            t=step/48;u=1-t
            points.append(tuple(u**3*p[i]+3*u*u*t*a[i]+3*u*t*t*b[i]+t**3*end[i] for i in (0,1)))
    return points

def mark_layer(source=None):
    if source is not None:
        # Preserve the actual upload; remove only the dark background for
        # adaptive foreground transparency. Do not synthesize new geometry.
        raw=Image.open(source).convert("RGB")
        gray=ImageOps.grayscale(raw)
        mask=gray.point(lambda v:max(0,min(255,round((v-45)*255/190))))
        bbox=mask.getbbox()
        if bbox is None:raise ValueError("square logo artwork has no bright mark")
        raw=raw.convert("RGBA");raw.putalpha(mask)
        return raw.crop(bbox)
    # Supersample the traced fallback before resizing to launcher densities.
    scale=3
    width,height=BOX[2]-BOX[0],BOX[3]-BOX[1]
    layer=Image.new("RGBA",(width*scale,height*scale))
    draw=ImageDraw.Draw(layer)
    for white,start,curves in PATHS:
        points=cubic_points(start,curves)
        draw.polygon([((x-BOX[0])*scale,(y-BOX[1])*scale) for x,y in points],
                     fill=WHITE+(255,) if white else (0,0,0,0))
    return layer

def place_mark(image, mark, center, width):
    w=round(width);h=round(w*mark.height/mark.width)
    layer=mark.resize((w,h),Image.Resampling.LANCZOS)
    pos=(round(center[0]-w/2),round(center[1]-h/2))
    if image.mode=="RGBA":image.alpha_composite(layer,pos)
    else:image.paste(layer,pos,layer)

def save(img,path,size):
    path.parent.mkdir(parents=True,exist_ok=True)
    img.resize(size,Image.Resampling.LANCZOS).save(path)

def render_banner(res,mark,wide_art=None):
    if wide_art is not None:
        wide=Image.open(wide_art).convert("RGB")
        if abs(wide.width/wide.height-16/9)>.03:raise ValueError("wide logo must be 16:9")
        save(wide,res/"drawable-xhdpi/tv_banner.png",(640,360));return wide
    scale=4
    banner=Image.new("RGB",(640*scale,360*scale),NAVY)
    place_mark(banner,mark,(142*scale,174*scale),176*scale)
    draw=ImageDraw.Draw(banner)
    for label,x,y,height,max_width in (("GrandVisor",237,156,48,345),("Multiview",243,205,31,218)):
        size=int(height*scale*1.4)
        while True:
            font=ImageFont.truetype(str(Path(__file__).parent/"branding/Montserrat.ttf"),size)
            font.set_variation_by_name("SemiBold")
            box=draw.textbbox((0,0),label,font=font)
            if font.getlength(label)<=max_width*scale and box[3]-box[1]<=height*scale:break
            size-=1
        baseline=y*scale-(box[1]+box[3])/2
        if label!="GrandVisor":
            draw.text((x*scale,baseline),label,font=font,fill=WHITE);continue
        prefix="GrandVis";px=x*scale
        draw.text((px,baseline),prefix,font=font,fill=WHITE)
        ox=px+font.getlength(prefix)
        ob=font.getbbox("o")
        w=font.getlength("o");top=baseline+ob[1];bottom=baseline+ob[3];h=bottom-top
        draw.ellipse((ox,top,ox+w,bottom),fill=WHITE)
        # The reference wordmark uses a helmet-visor 'o', not a standard hole.
        visor=cubic_points((.13,.43),(
            ((.31,.46),(.63,.46),(.86,.38)),
            ((.91,.37),(.91,.44),(.89,.54)),
            ((.87,.66),(.75,.72),(.58,.74)),
            ((.38,.76),(.20,.70),(.14,.63)),
            ((.10,.58),(.09,.47),(.13,.43)),
        ))
        draw.polygon([(ox+w*x,top+h*y) for x,y in visor],fill=NAVY)
        draw.text((ox+w,baseline),"r",font=font,fill=WHITE)
    save(banner,res/"drawable-xhdpi/tv_banner.png",(640,360))
    return banner

def render_wordmark(res,banner):
    # Derive the in-app wordmark from the same lockup as the TV banner.
    # Crop the first line only, preserve the exact custom visor shape and
    # make the navy area transparent for use on other dark app surfaces.
    w,h=banner.size
    crop=banner.crop((round(w*.369),round(h*.32),round(w*.938),round(h*.515)))
    mask=ImageOps.grayscale(crop).point(lambda v:max(0,min(255,round((v-22)*255/222))))
    bbox=mask.point(lambda v:255 if v>18 else 0).getbbox()
    if bbox is None:raise ValueError("wide logo has no wordmark")
    mask=mask.crop(bbox)
    layer=Image.new("RGBA",mask.size,WHITE+(255,))
    layer.putalpha(mask)
    width=960
    save(layer,res/"drawable-nodpi/grandvisor_wordmark.png",(width,round(width*layer.height/layer.width)))

def generate(res,preview,square_art=None,wide_art=None):
    mark=mark_layer(square_art)
    fg=Image.new("RGBA",(S,S),(0,0,0,0))
    # 51.8dp wide and approximately 31dp high: entire car fits within
    # the central 66dp adaptive-icon safe circle on common launcher masks.
    place_mark(fg,mark,(S/2,S/2),S*.48)
    full=Image.new("RGBA",(S,S),NAVY+(255,));full.alpha_composite(fg)
    crop=int(S*18/108)
    legacy=full.crop((crop,crop,S-crop,S-crop));side=legacy.width
    square_mask=Image.new("L",legacy.size,0)
    ImageDraw.Draw(square_mask).rounded_rectangle((0,0,side-1,side-1),radius=side//5,fill=255)
    round_mask=Image.new("L",legacy.size,0)
    ImageDraw.Draw(round_mask).ellipse((0,0,side-1,side-1),fill=255)
    square=legacy.copy();square.putalpha(square_mask)
    rounded=legacy.copy();rounded.putalpha(round_mask)
    for density,factor in DENSITIES.items():
        folder=res/f"mipmap-{density}"
        layer=round(108*factor);icon=round(48*factor)
        save(fg,folder/"ic_launcher_foreground.png",(layer,layer))
        save(square,folder/"ic_launcher.png",(icon,icon))
        save(rounded,folder/"ic_launcher_round.png",(icon,icon))
    save(rounded,preview,(512,512))
    render_wordmark(res,render_banner(res,mark,wide_art))

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("res",type=Path);p.add_argument("preview",type=Path)
    p.add_argument("--square-art",type=Path);p.add_argument("--wide-art",type=Path)
    args=p.parse_args()
    generate(args.res,args.preview,args.square_art,args.wide_art)
