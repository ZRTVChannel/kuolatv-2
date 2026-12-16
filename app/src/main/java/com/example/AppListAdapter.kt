package com.example

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.model.InstalledAppInfo

class AppListAdapter(
    private val onAppClick: (InstalledAppInfo) -> Unit
) : RecyclerView.Adapter<AppListAdapter.AppViewHolder>() {

    private val items = mutableListOf<InstalledAppInfo>()

    fun submitList(apps: List<InstalledAppInfo>) {
        items.clear()
        items.addAll(apps)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_installed_app, parent, false)
        return AppViewHolder(view)
    }

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        holder.bind(items[position], onAppClick)
    }

    override fun getItemCount(): Int = items.size

    class AppViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivIcon: ImageView = itemView.findViewById(R.id.iv_app_icon)
        private val tvName: TextView = itemView.findViewById(R.id.tv_app_name)

        fun bind(app: InstalledAppInfo, onAppClick: (InstalledAppInfo) -> Unit) {
            ivIcon.setImageDrawable(app.icon)
            tvName.text = app.label

            itemView.setOnClickListener {
                onAppClick(app)
            }

            itemView.setOnFocusChangeListener { v, hasFocus ->
                val targetScale = if (hasFocus) 1.05f else 1.0f
                v.animate()
                    .scaleX(targetScale)
                    .scaleY(targetScale)
                    .setDuration(120L)
                    .start()
            }
        }
    }
}
