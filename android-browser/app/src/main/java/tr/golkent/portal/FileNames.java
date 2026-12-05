package tr.golkent.portal;
final class FileNames {
    static String safe(String name){
        String n=(name==null?"dosya":name).replaceAll("[\\\\/\\p{Cntrl}]","_").trim();
        if(n.isEmpty()||n.equals(".")||n.equals(".."))n="dosya";
        return n.length()>180?n.substring(0,180):n;
    }
}
