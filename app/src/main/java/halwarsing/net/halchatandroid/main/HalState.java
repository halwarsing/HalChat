package halwarsing.net.halchatandroid.main;

import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;

import halwarsing.net.halchatandroid.R;

//Общее состояние экрана (layout/hal_state): иконка, заголовок, текст и одна кнопка
public final class HalState {
    private HalState() {
    }

    /**
     * Заполняет состояние. Видимость самого блока меняет экран
     *
     * @param state Корень include layout/hal_state
     * @param icon Иконка
     * @param title Заголовок
     * @param text Пояснение, 0 - без него
     * @param action Подпись кнопки, 0 - без кнопки
     * @param actionIcon Иконка кнопки
     * @param onAction Нажатие на кнопку, без кнопки - null
     * @return void
     */
    public static void bind(View state,int icon,CharSequence title,int text,int action,int actionIcon,Runnable onAction) {
        ((ImageView)state.findViewById(R.id.stateIcon)).setImageResource(icon);
        ((TextView)state.findViewById(R.id.stateTitle)).setText(title);
        TextView textView=state.findViewById(R.id.stateText);
        textView.setVisibility(text==0?View.GONE:View.VISIBLE);
        if(text!=0)textView.setText(text);
        MaterialButton button=state.findViewById(R.id.stateAction);
        button.setVisibility(action==0?View.GONE:View.VISIBLE);
        if(action==0)return;
        button.setText(action);
        button.setIconResource(actionIcon);
        button.setOnClickListener((View v)->onAction.run());
    }
}
