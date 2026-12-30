import golf.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.Collectors;

/**
 * Development-time exporter, run at the repo root against :core:jar and
 * kotlin-stdlib. Xcode only consumes the checked-in course resource.
 * Uses the Kotlin course itself, including the seeded placement and rejection
 * rules, so every tree, foundation and hand-placed guard lands in the same spot.
 */
class ExportBay {
    private static String json(Object x) {
        if (x == null) return "null";
        if (x instanceof String || x instanceof Enum<?>)
            return "\"" + x.toString().replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n") + "\"";
        if (x instanceof Number) return x.toString();
        if (x instanceof V v) return json(List.of(v.getX(),v.getY(),v.getZ()));
        if (x instanceof Collection<?> c)
            return c.stream().map(ExportBay::json).collect(Collectors.joining(",","[","]"));
        if (x instanceof Map<?,?> m) return m.entrySet().stream()
            .map(p -> json(p.getKey())+":"+json(p.getValue())).collect(Collectors.joining(",","{","}"));
        if (x instanceof Cut c) return obj("y",c.getY(),"center",c.getCenter(),"half",c.getHalf());
        if (x instanceof Oval o) return obj("x",o.getX(),"y",o.getY(),"rx",o.getRx(),"ry",o.getRy(),
            "bend",o.getBend(),"style",o.getStyle(),"level",o.getLevel(),"islet",o.getIslet());
        if (x instanceof Islet i) return obj("bank",i.getBank(),"approach",i.getApproach(),
            "landing",i.getLanding(),"halfWidth",i.getHalfWidth());
        if (x instanceof Tree t) return obj("kind",t.getSpecies(),"p",t.getOrigin(),
            "radius",t.getRadius(),"height",t.getHeight());
        if (x instanceof Building b) return obj("label",b.getLabel(),"p",b.getOrigin(),
            "halfX",b.getHalfX(),"halfY",b.getHalfY(),"height",b.getHeight(),
            "span",b.getSpan(),"parts",b.getSolids());
        // All parts are shells of two corresponding convex rings, including the blades.
        if (x instanceof Solid s) return obj("material",s.getFaces().get(0).getMaterial(),
            "impact",s.getKind(),"lower",s.getFaces().get(0).getPoints(),"upper",s.getFaces().get(1).getPoints());
        throw new IllegalArgumentException(x.toString());
    }
    private static String obj(Object... pairs) {
        Map<String,Object> data=new LinkedHashMap<>();
        for (int i=0;i<pairs.length;i+=2) data.put((String)pairs[i],pairs[i+1]);
        return json(data);
    }

    // Land is expressed as a small authoring DSL of three literal-valued
    // commands. Reject other commands instead of silently flattening a hole.
    static List<Map<String,Object>> relief(String source,Site site) {
        Matcher block=Pattern.compile("Site\\."+site+"\\s*->\\s*\\{([^}]*)}").matcher(source);
        if(!block.find()) throw new IllegalArgumentException("Missing terrain "+site);
        var features=new ArrayList<Map<String,Object>>();
        for(String line:block.group(1).lines().toList()){
            String s=line.strip().split("//",2)[0].strip();
            if(s.isBlank()) continue;
            Matcher m=Pattern.compile("(terrace|dome|breakAt)\\(([^)]+)\\)").matcher(s);
            if(!m.matches()) throw new IllegalArgumentException(s);
            var values=Arrays.stream(m.group(2).split(",")).map(Double::parseDouble).toList();
            var item=new LinkedHashMap<String,Object>();
            item.put("kind",m.group(1));
            item.put("values",values);
            features.add(item);
        }
        return features;
    }
    public static void main(String[] args) throws Exception {
        String land=Files.readString(Path.of("core/src/main/kotlin/golf/Landscape.kt"));
        land=land.substring(land.indexOf("private fun sculpt("));
        List<String> holes=new ArrayList<>();
        for(Hole h:Bay.INSTANCE.getHoles()){
            Site site=h.getSite();
            holes.add(obj("id",site,"title",site.getTitle(),"difficulty",site.getDifficulty(),
                "signature",site.getSignature(),"district",LandscapeKt.getDistrict(h),
                "opening",site.getOpeningDegrees(),"par",h.getPar(),"length",h.getLength(),
                "width",h.getWidth(),"margin",h.getMargin(),"wind",h.getWind(),"grade",h.getDownhill(),
                "green",h.getGreen(),"cuts",h.getCuts(),"lakes",h.getLakes(),"traps",h.getTraps(),
                "tactic",h.getTactic(),"relief",relief(land,site),
                "buildings",h.getScenery().getBuildings(),
                "trees",h.getScenery().getObjects().stream().filter(Tree.class::isInstance).toList()));
        }
        String payload="{\"id\":"+json(Bay.CONTENT_ID)+",\"version\":"+Bay.VERSION+",\"holes\":[\n"+
            String.join(",\n",holes)+"\n]}\n";
        Files.writeString(Path.of("ios/PocketGolfCore/Sources/PocketGolfCore/Resources/TideBay.json"),payload);
    }
}
