UA="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
for h in DawoodKidsTV zadalhorof "%D8%B3%D9%83%D8%B1%D9%88%D9%86%D9%88%D9%86%D8%A7"; do
  curl -sL -A "$UA" -H "Cookie: CONSENT=YES+1; SOCS=CAI" -o h.html "https://www.youtube.com/@$h"
  id=$(grep -o '<link rel="canonical" href="https://www.youtube.com/channel/UC[A-Za-z0-9_-]*' h.html | head -1 | grep -o 'UC.*')
  [ -z "$id" ] && id=$(grep -o '"externalId":"UC[A-Za-z0-9_-]*' h.html | head -1 | grep -o 'UC.*')
  t=$(grep -o '<meta property="og:title" content="[^"]*"' h.html | head -1 | sed 's/.*content="//;s/"$//')
  n=$(curl -s -A "$UA" "https://www.youtube.com/feeds/videos.xml?channel_id=$id" | grep -c "<entry>")
  echo "$h | $id | $t | feed:$n"
done
