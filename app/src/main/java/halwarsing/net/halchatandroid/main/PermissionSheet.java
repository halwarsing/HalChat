package halwarsing.net.halchatandroid.main;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

import java.util.function.BooleanSupplier;

import halwarsing.net.halchatandroid.R;

//«Нужно разрешение» (sheet_permission): объяснение перед системным окном или путь в настройки. Что просить, решает HalPermissions
public final class PermissionSheet {
    private PermissionSheet() {
    }

    /**
     * Показывает объяснение
     *
     * @param activity Экран
     * @param icon Иконка
     * @param title Заголовок
     * @param text Зачем нужно разрешение
     * @param onAllow Нажали «Разрешить»: здесь открыть системное окно
     * @param onLater «Не сейчас» или закрыли лист, может быть null
     * @return Лист
     */
    public static BottomSheetDialog show(AppCompatActivity activity,int icon,int title,CharSequence text,Runnable onAllow,Runnable onLater) {
        BottomSheetDialog sheet=create(activity,icon,title,text,onLater);
        sheet.findViewById(R.id.permAllow).setOnClickListener((View v)->{
            sheet.dismiss();
            onAllow.run();
        });
        sheet.show();
        return sheet;
    }

    /**
     * Показывает путь в настройках телефона. Вернулись с разрешением - лист закрывается, без него - остаётся
     *
     * @param activity Экран
     * @param icon Иконка
     * @param title Заголовок
     * @param text Зачем нужно разрешение
     * @param label Подпись над путём
     * @param path Путь
     * @param settings Экран настроек
     * @param isAllowed Проверка разрешения
     * @param onAllowed Разрешили в настройках, может быть null
     * @param onLater «Не сейчас» или закрыли лист, может быть null
     * @return Лист
     */
    public static BottomSheetDialog showSettings(AppCompatActivity activity,int icon,int title,CharSequence text,int label,String path,Intent settings,
                                                 BooleanSupplier isAllowed,Runnable onAllowed,Runnable onLater) {
        BottomSheetDialog sheet=create(activity,icon,title,text,onLater);
        sheet.findViewById(R.id.permSteps).setVisibility(View.VISIBLE);
        ((TextView)sheet.findViewById(R.id.permStepsLabel)).setText(label);
        ((TextView)sheet.findViewById(R.id.permStepsPath)).setText(path);
        Button allow=sheet.findViewById(R.id.permAllow);
        allow.setText(R.string.perm_settings);
        if(allow instanceof MaterialButton) {
            MaterialButton button=(MaterialButton)allow;
            button.setIconResource(R.drawable.ic_open_ext);
            button.setIconTint(ColorStateList.valueOf(Color.WHITE));
            button.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        }
        allow.setOnClickListener((View v)->HalPermissions.openSettings(activity,settings));

        LifecycleEventObserver observer=(owner,event)->{
            if(event!=Lifecycle.Event.ON_RESUME||!isAllowed.getAsBoolean())return;
            sheet.dismiss();
            if(onAllowed!=null)onAllowed.run();
        };
        activity.getLifecycle().addObserver(observer);
        sheet.setOnDismissListener(d->activity.getLifecycle().removeObserver(observer));
        sheet.show();
        return sheet;
    }

    private static BottomSheetDialog create(AppCompatActivity activity,int icon,int title,CharSequence text,Runnable onLater) {
        BottomSheetDialog sheet=new BottomSheetDialog(activity);
        sheet.setContentView(R.layout.sheet_permission);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        ((ImageView)sheet.findViewById(R.id.permIcon)).setImageResource(icon);
        ((TextView)sheet.findViewById(R.id.permTitle)).setText(title);
        ((TextView)sheet.findViewById(R.id.permText)).setText(text);
        sheet.findViewById(R.id.permLater).setOnClickListener((View v)->sheet.cancel());
        if(onLater!=null)sheet.setOnCancelListener(d->onLater.run());
        return sheet;
    }
}
