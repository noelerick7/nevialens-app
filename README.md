# NEVIALENS 📷

![Logo NEVIALENS](assets/logo.png)

App kamera Android an kreyòl, vèsyon 1.0.1.

## Sa l fè

- **Foto** an gwo rezolisyon: chwazi **Maksimòm**, **4K**, **1080p** oswa **720p**.
  Foto yo sove nan galri a (dosye `Pictures/NEVIALENS`), epi app la montre
  rezolisyon reyèl la apre chak foto (pa egzanp 3840×2160, ~8.3 MP).
- **Videyo MP4** nan galri a (dosye `Movies/NEVIALENS`), ak son si w bay
  aksè mikwo a. Kalite a swiv menm chwa rezolisyon an (4K = UHD si
  telefòn nan sipòte l).
- **Zoom**: curseur a oswa zongle ekran an ak de dwèt (pinch).
- **Mòd Pòtre (photoshoot)**: moun nan rete klè, fon an vin flou.
  Curseur **Flou fon an** ogmante oswa diminye entansite/opasite flou a.
- **Netwaye foto a**: opsyon nan Paramèt ki amelyore kontras, koulè ak
  netete pandan w ap pran foto a.
- **Flash**, **kamera devan/dèyè**.
- **San entènèt**: tout bagay mache offline. Entènèt sèvi **sèlman** pou
  bouton **🔄 Verifye mizajou** nan **⚙ Paramèt**, ki tcheke dènye vèsyon
  an sou GitHub (`noelerick7/nevialens-app`), telechaje `Nevialens.apk`
  epi louvri enstalasyon an.

## Limit onèt (materyèl telefòn nan)

- Rezolisyon maksimòm, megapiksèl (pa egzanp 25 MP) ak 4K depann de
  kamera telefòn nan. NEVIALENS mande pi gwo kalite telefòn nan bay,
  men li pa ka kreye piksèl kamera a pa genyen.
- Zoom nan se zoom kamera a bay (optik si telefòn nan genyen l, sinon
  dijital). Zoom dijital twòp ap bese kalite imaj la.
- Mòd pòtre a itilize segmentasyon ML Kit sou telefòn nan; si modèl la
  pa disponib, app la itilize yon mask oval sekou (sant klè, bò flou).

## Bati APK a

GitHub Actions: workflow **Build NEVIALENS APK** (`.github/workflows/build-apk.yml`)
bati yon APK debug epi pibliye release **v1.0.1** ak fichye `Nevialens.apk`.

⚠️ Vèsyon 1.0.1 la se yon APK **debug** pou premye enstalasyon ak tès.
Anvan distribisyon piblik ak mizajou regilye, fòk yon kle siyati release
konsistan (keystore lokal nan `signing/`, ki pa janm monte sou GitHub,
ak sekrè GitHub Actions pou workflow a) pou chak nouvo vèsyon ka enstale
sou ansyen an san efase app la.

## Pèmisyon

- Kamera (obligatwa), mikwo (son videyo), entènèt (mizajou sèlman),
  enstale mizajou.
