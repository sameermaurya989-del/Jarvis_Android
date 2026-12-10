from kivy.app import App
from kivy.uix.boxlayout import BoxLayout
from kivy.uix.label import Label
from kivy.uix.button import Button
from kivy.core.window import Window

Window.clearcolor = (0.02, 0.03, 0.08, 1)

class JarvisApp(App):
    def build(self):
        layout = BoxLayout(
            orientation="vertical",
            padding=30,
            spacing=25
        )

        title = Label(
            text="J.A.R.V.I.S",
            font_size=38,
            color=(0, 0.8, 1, 1)
        )

        status = Label(
            text="HELLO SAMEER\nI AM READY",
            font_size=22
        )

        mic = Button(
            text="🎙 START JARVIS",
            font_size=24,
            size_hint=(1, 0.25),
            background_color=(0, 0.4, 0.8, 1)
        )

        layout.add_widget(title)
        layout.add_widget(status)
        layout.add_widget(mic)

        return layout

JarvisApp().run()
