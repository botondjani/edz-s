# Képernyőképek egymás mellé: python3 tools/kepek.py ki.png ma statisztika-fent ...  (a /tmp/p mappából)
import sys
from PIL import Image
n=sys.argv[2:];a=[]
for x in n:
    i=Image.open(f'/tmp/p/{x}.png').convert('RGB');i=i.resize((480,i.height*480//i.width));a.append(i)
s=Image.new('RGB',(sum(i.width+12 for i in a),max(i.height for i in a)),'#5a7d9a');x=0
for i in a:s.paste(i,(x,0));x+=i.width+12
s.save(sys.argv[1])
