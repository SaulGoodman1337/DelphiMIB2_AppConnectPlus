package projectionkeys.active;
import org.dsi.ifc.androidauto2.DSIAndroidAuto2;
import org.dsi.ifc.androidauto2.Constants;
import org.dsi.ifc.carplay.DSICarplay;
/** Real OEM category commands, called only after verified permission. */
public final class CategorySender {
    private CategorySender(){}
    public static int send(int method,Object endpoint,int key){
        if(key!=1&&key!=3&&key!=4)return ActiveSwitch.NO_SEND;
        try{
            if(method==8&&endpoint instanceof DSIAndroidAuto2){
                DSIAndroidAuto2 aa=(DSIAndroidAuto2)endpoint;
                int code=key==3?Constants.BUTTON_TEL:key==4?Constants.BUTTON_NAVIGATION:Constants.BUTTON_MEDIA;
                aa.postButtonEvent(code,Constants.BUTTONSTATE_PRESSED);
                aa.postButtonEvent(code,Constants.BUTTONSTATE_RELEASED);
            }else if(method==4&&endpoint instanceof DSICarplay){
                DSICarplay cp=(DSICarplay)endpoint;
                cp.requestUI(key==3?DSICarplay.UI_PHONE:key==4?DSICarplay.UI_NAVIGATION:DSICarplay.UI_MEDIA);
            }else return ActiveSwitch.NO_SEND;
            return ActiveSwitch.SENT;
        }catch(RuntimeException e){return ActiveSwitch.UNCERTAIN;}catch(LinkageError e){return ActiveSwitch.UNCERTAIN;}
    }
}
